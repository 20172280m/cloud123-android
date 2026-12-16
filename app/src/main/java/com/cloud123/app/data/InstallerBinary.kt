package com.cloud123.app.data

import java.io.ByteArrayOutputStream
import java.util.zip.CRC32
import java.util.zip.DeflaterOutputStream
import java.util.zip.Inflater

/** 仅用于读取不可信安装包资源的有界视图；不加载或执行任何程序。 */
internal class BinaryView(val bytes: ByteArray) {
    val size get() = bytes.size
    fun check(p: Int, n: Int) { require(p >= 0 && n >= 0 && p <= size - n) { "资源数据截断" } }
    fun u8(p: Int): Int { check(p, 1); return bytes[p].toInt() and 255 }
    fun le16(p: Int): Int = u8(p) or (u8(p+1) shl 8)
    fun le32(p: Int): Long { check(p,4); return (0..3).fold(0L) { v,i -> v or (u8(p+i).toLong() shl (i*8)) } }
    fun be(p: Int, n: Int): Long { check(p,n); require(n in 1..8); return (0 until n).fold(0L) { v,i -> require(v <= (Long.MAX_VALUE ushr 8)); (v shl 8) or u8(p+i).toLong() } }
    fun int(p: Int): Int = le32(p).also { require(it <= Int.MAX_VALUE) }.toInt()
    fun signed(p: Int): Int = le32(p).toInt()
    fun slice(p: Int, n: Int): ByteArray { check(p,n); return bytes.copyOfRange(p,p+n) }
    fun ascii(p: Int,n: Int): String = slice(p,n).toString(Charsets.ISO_8859_1)
}

/** PNG重建、ICO/DIB、ICNS和苹果CgBI。纯Kotlin，便于最终回归时用格式样本测试。 */
object InstallerImages {
    private val signature = byteArrayOf(-119,80,78,71,13,10,26,10)
    fun isPng(b: ByteArray) = b.size >= 8 && b.copyOfRange(0,8).contentEquals(signature)
    private fun be(n: Int) = byteArrayOf((n ushr 24).toByte(),(n ushr 16).toByte(),(n ushr 8).toByte(),n.toByte())
    private fun chunk(type: String, data: ByteArray): ByteArray {
        val payload = type.toByteArray(Charsets.US_ASCII)+data
        return be(data.size)+payload+be(CRC32().apply { update(payload) }.value.toInt())
    }
    fun png(width: Int,height: Int,rgba: ByteArray): ByteArray {
        require(width in 1..1024 && height in 1..1024 && rgba.size == width*height*4)
        val zipped=ByteArrayOutputStream()
        DeflaterOutputStream(zipped).use { out -> repeat(height) { y -> out.write(0);out.write(rgba,y*width*4,width*4) } }
        return signature+chunk("IHDR",be(width)+be(height)+byteArrayOf(8,6,0,0,0))+chunk("IDAT",zipped.toByteArray())+chunk("IEND",byteArrayOf())
    }
    fun normalize(bytes: ByteArray): ByteArray {
        val b=BinaryView(bytes)
        return when {
            bytes.size>=8 && b.ascii(0,4)=="icns" -> icns(bytes)
            bytes.size>=6 && b.le16(0)==0 && b.le16(2)==1 -> ico(bytes)
            isPng(bytes) -> cgbi(bytes) ?: bytes
            else -> bytes
        }
    }
    fun icns(bytes: ByteArray): ByteArray {
        val b=BinaryView(bytes);require(b.ascii(0,4)=="icns")
        val end=b.be(4,4).also { require(it in 8..b.size.toLong()) }.toInt()
        var p=8;var best: ByteArray?=null;var area=0L
        while(p<end) {
            b.check(p,8);val length=b.be(p+4,4).also { require(it in 8..(end-p).toLong()) }.toInt()
            val image=b.slice(p+8,length-8)
            if(isPng(image) && image.size>=24) {
                val png=BinaryView(image);val w=png.be(16,4);val h=png.be(20,4)
                if(w in 1..1024 && h in 1..1024 && w*h>area) {best=image;area=w*h}
            }
            p+=length
        }
        return cgbi(best ?: error("ICNS没有PNG图标")) ?: best!!
    }
    fun ico(bytes: ByteArray): ByteArray {
        val b=BinaryView(bytes);require(b.le16(0)==0 && b.le16(2)==1)
        val count=b.le16(4);require(count in 1..256);b.check(6,count*16)
        val candidates=(0 until count).mapNotNull { i ->
            val p=6+i*16;val w=b.u8(p).let { if(it==0)256 else it };val h=b.u8(p+1).let { if(it==0)256 else it }
            val n=b.le32(p+8);val off=b.le32(p+12)
            if(n in 1..8*1024*1024 && off>=6+count*16 && off+n<=b.size) Triple(w,h,b.slice(off.toInt(),n.toInt())) else null
        }.sortedByDescending { it.first*it.second }
        for((w,h,image) in candidates) {
            val result=runCatching { if(isPng(image)) cgbi(image) ?: image else dib(image,w,h) }.getOrNull()
            if(result!=null)return result
        }
        error("ICO没有可解码图标")
    }
    fun dib(bytes: ByteArray,width: Int,height: Int): ByteArray {
        val b=BinaryView(bytes);val header=b.int(0)
        require(header>=40 && header<=b.size && width in 1..1024 && height in 1..1024)
        val storedHeight=b.signed(8);require(b.signed(4)==width && storedHeight!=Int.MIN_VALUE && kotlin.math.abs(storedHeight) in listOf(height,height*2) && b.le16(12)==1)
        val bits=b.le16(14);val compression=b.int(16)
        require(bits in listOf(1,4,8,24,32) && (compression==0 || compression==3 && bits==32))
        val colors=if(bits<=8)b.int(32).let { if(it==0)1 shl bits else it } else 0
        require(colors<=256)
        val masks=if(compression==3 && header==40)12 else 0
        val data=header+masks+colors*4;val stride=((width*bits+31)/32)*4;val maskStride=((width+31)/32)*4
        b.check(data,stride*height)
        val maskStart=data+stride*height;val hasMask=storedHeight.let { kotlin.math.abs(it)==height*2 } && maskStart.toLong()+maskStride.toLong()*height<=b.size
        val hasAlpha=bits==32 && compression==0 && (0 until height).any { y -> (0 until width).any { x -> b.u8(data+y*stride+x*4+3)!=0 } }
        val red=if(compression==3)b.le32(40) else 0xff0000L
        val green=if(compression==3)b.le32(44) else 0xff00L
        val blue=if(compression==3)b.le32(48) else 0xffL
        fun component(v: Long,mask: Long): Int {
            require(mask!=0L);val shift=java.lang.Long.numberOfTrailingZeros(mask);val max=mask ushr shift
            return (((v and mask) ushr shift)*255/max).toInt()
        }
        val rgba=ByteArray(width*height*4)
        repeat(height) { y ->
            val sourceY=if(storedHeight<0)y else height-1-y
            val row=data+sourceY*stride
            repeat(width) { x ->
                val out=(y*width+x)*4;var r: Int;var g: Int;var blueValue: Int;var a=255
                if(bits==32 && compression==3) { val v=b.le32(row+x*4);r=component(v,red);g=component(v,green);blueValue=component(v,blue) }
                else if(bits>=24) {val at=row+x*(bits/8);blueValue=b.u8(at);g=b.u8(at+1);r=b.u8(at+2);if(hasAlpha)a=b.u8(at+3)}
                else {
                    val index=when(bits) { 8 -> b.u8(row+x);4 -> (b.u8(row+x/2) ushr (if(x%2==0)4 else 0)) and 15;else -> (b.u8(row+x/8) ushr (7-x%8)) and 1 }
                    require(index<colors);val at=header+masks+index*4;blueValue=b.u8(at);g=b.u8(at+1);r=b.u8(at+2)
                }
                if(!hasAlpha && hasMask && b.u8(maskStart+sourceY*maskStride+x/8) and (1 shl (7-x%8))!=0)a=0
                rgba[out]=r.toByte();rgba[out+1]=g.toByte();rgba[out+2]=blueValue.toByte();rgba[out+3]=a.toByte()
            }
        }
        return png(width,height,rgba)
    }
    /** 苹果CgBI使用raw deflate与预乘BGRA；先还原PNG滤波再解除预乘。 */
    fun cgbi(bytes: ByteArray): ByteArray? {
        if(!isPng(bytes))return null
        val b=BinaryView(bytes);var p=8;var cgbi=false;var width=0;var height=0;var channels=0
        val compressed=ByteArrayOutputStream()
        while(p<b.size) {
            b.check(p,12);val n=b.be(p,4).also { require(it<=(b.size-p-12).toLong()) }.toInt();val type=b.ascii(p+4,4)
            when(type) {
                "CgBI" -> cgbi=true
                "IHDR" -> {require(n==13);width=b.be(p+8,4).toInt();height=b.be(p+12,4).toInt();require(b.u8(p+16)==8 && b.u8(p+20)==0);channels=when(b.u8(p+17)){2->3;6->4;else->0}}
                "IDAT" -> compressed.write(bytes,p+8,n)
            }
            p+=12+n;if(type=="IEND")break
        }
        if(!cgbi)return null
        require(width in 1..1024 && height in 1..1024 && channels in 3..4)
        val stride=width*channels;val expected=height*(stride+1);val raw=ByteArray(expected);val inflater=Inflater(true)
        try {
            inflater.setInput(compressed.toByteArray());var n=0
            while(n<raw.size) {val got=inflater.inflate(raw,n,raw.size-n);require(got>0);n+=got}
            val extra=ByteArray(1);require(inflater.inflate(extra)==0 && inflater.finished())
        } finally {inflater.end()}
        val scan=ByteArray(stride*height)
        fun paeth(a:Int,b:Int,c:Int):Int {val v=a+b-c;val da=kotlin.math.abs(v-a);val db=kotlin.math.abs(v-b);val dc=kotlin.math.abs(v-c);return if(da<=db && da<=dc)a else if(db<=dc)b else c}
        repeat(height) { y ->
            val filter=raw[y*(stride+1)].toInt() and 255;require(filter in 0..4)
            repeat(stride) { x ->
                val at=y*stride+x;val left=if(x>=channels)scan[at-channels].toInt() and 255 else 0
                val above=if(y>0)scan[at-stride].toInt() and 255 else 0;val corner=if(y>0 && x>=channels)scan[at-stride-channels].toInt() and 255 else 0
                val add=when(filter){1->left;2->above;3->(left+above)/2;4->paeth(left,above,corner);else->0}
                scan[at]=(raw[y*(stride+1)+1+x].toInt()+add).toByte()
            }
        }
        val rgba=ByteArray(width*height*4)
        repeat(width*height) { i ->
            val a=if(channels==4)scan[i*channels+3].toInt() and 255 else 255
            fun straight(index:Int):Byte {val c=scan[i*channels+index].toInt() and 255;return (if(a==0)0 else minOf(255,(c*255+a/2)/a)).toByte()}
            rgba[i*4]=straight(2);rgba[i*4+1]=straight(1);rgba[i*4+2]=straight(0);rgba[i*4+3]=a.toByte()
        }
        return png(width,height,rgba)
    }
}
