package com.cloud123.app.data

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.zip.CRC32
import java.util.zip.Deflater
import java.util.zip.DeflaterOutputStream

class InstallerBinaryTest {
    private fun le(b:ByteArray,p:Int,v:Long,n:Int=4) { repeat(n){b[p+it]=(v ushr (it*8)).toByte()} }
    private fun be(n:Int)=byteArrayOf((n ushr 24).toByte(),(n ushr 16).toByte(),(n ushr 8).toByte(),n.toByte())
    private fun chunk(tag:String,data:ByteArray):ByteArray {val payload=tag.toByteArray()+data;return be(data.size)+payload+be(CRC32().apply { update(payload) }.value.toInt())}
    // Android's compile bootclasspath omits java.desktop; decode with the host JDK
    // through reflection so this test still validates pixels using an independent decoder.
    private fun image(png: ByteArray): Any = Class.forName("javax.imageio.ImageIO")
        .getMethod("read", java.io.InputStream::class.java).invoke(null, png.inputStream()) ?: error("Invalid PNG")
    private fun pixel(image: Any, x: Int = 0, y: Int = 0): Int = image.javaClass
        .getMethod("getRGB", Integer.TYPE, Integer.TYPE).invoke(image, x, y) as Int
    private fun color(png:ByteArray)=pixel(image(png))
    private fun png()=InstallerImages.png(1,1,byteArrayOf(-1,0,0,-1))
    private fun ico(image:ByteArray)=ByteArray(22).also {le(it,2,1,2);le(it,4,1,2);it[6]=1;it[7]=1;le(it,12,32,2);le(it,14,image.size.toLong());le(it,18,22)}+image
    private fun dib(bits:Int=32,alpha:Int=128):ByteArray = ByteArray(48).also {
        le(it,0,40);le(it,4,1);le(it,8,2);le(it,12,1,2);le(it,14,bits.toLong(),2)
        it[42]=(-1).toByte();if(bits==32)it[43]=alpha.toByte()
    }
    private fun reject(block:()->Unit) {try {block();fail("应拒绝损坏或过大资源")}catch(_:IllegalArgumentException){}catch(_:IllegalStateException){}}
    @Test fun pngWriterProducesStandardImage() {assertEquals(0xffff0000.toInt(),color(png()))}
    @Test fun icoUsesPngAndDibFallback() {
        assertEquals(0xffff0000.toInt(),color(InstallerImages.ico(ico(png()))))
        assertEquals(0x80ff0000.toInt(),color(InstallerImages.ico(ico(dib()))))
    }
    @Test fun dibZeroAlphaUsesAndMask() {
        val image=dib(alpha=0);assertEquals(0xffff0000.toInt(),color(InstallerImages.dib(image,1,1)))
        image[44]=(-128).toByte();assertEquals(0,color(InstallerImages.dib(image,1,1)) ushr 24)
    }
    @Test fun rejectsTruncatedAndOversizedIco() {
        val bytes=ico(png());le(bytes,18,0x7fffffff);reject {InstallerImages.ico(bytes)}
        reject {InstallerImages.ico(ByteArray(6).also {le(it,2,1,2);le(it,4,257,2)})}
        reject {InstallerImages.dib(dib(),1025,1)}
        reject {InstallerImages.dib(dib().copyOf(42),1,1)}
    }
    @Test fun icnsChoosesLargestPng() {
        val small=chunk("icp4",png()) // ICNS uses length including type and length, not PNG CRC chunks.
        fun iconChunk(tag:String,data:ByteArray)=tag.toByteArray()+be(data.size+8)+data
        val big=InstallerImages.png(2,2,ByteArray(16){(-1).toByte()})
        val content=iconChunk("icp4",png())+iconChunk("icp5",big)
        val icns="icns".toByteArray()+be(content.size+8)+content
        assertArrayEquals(big,InstallerImages.icns(icns))
        reject {InstallerImages.icns(icns.copyOf(icns.size-1))}
        assertTrue(small.isNotEmpty())
    }
    private fun cgbi(filtered:ByteArray,width:Int=1,height:Int=1):ByteArray {
        val compressed=ByteArrayOutputStream();val deflater=Deflater(6,true)
        try {DeflaterOutputStream(compressed,deflater).use {it.write(filtered)}}finally {deflater.end()}
        return byteArrayOf(-119,80,78,71,13,10,26,10)+chunk("CgBI",byteArrayOf())+
            chunk("IHDR",be(width)+be(height)+byteArrayOf(8,6,0,0,0))+chunk("IDAT",compressed.toByteArray())+chunk("IEND",byteArrayOf())
    }
    @Test fun cgbiRestoresBgraAndUnpremultiplies() {
        val result=InstallerImages.cgbi(cgbi(byteArrayOf(0,0,0,(-128).toByte(),(-128).toByte())))!!
        assertEquals(0x80ff0000.toInt(),color(result))
        assertNull(InstallerImages.cgbi(png()))
    }
    @Test fun cgbiRestoresAllPngFilters() {
        // Two identical pixels/rows: expected BGRA = 0,0,128,128.
        for(filter in 0..4) {
            val pixel=intArrayOf(0,0,128,128);val bytes=ByteArray(2*(1+8))
            repeat(2){y->bytes[y*9]=filter.toByte();repeat(8){x->
                val v=pixel[x%4];val a=if(x>=4)v else 0;val b=if(y>0)v else 0;val c=if(y>0 && x>=4)v else 0
                val pred=when(filter){1->a;2->b;3->(a+b)/2;4->{val p=a+b-c;val pa=kotlin.math.abs(p-a);val pb=kotlin.math.abs(p-b);val pc=kotlin.math.abs(p-c);if(pa<=pb && pa<=pc)a else if(pb<=pc)b else c};else->0}
                bytes[y*9+1+x]=(v-pred).toByte()
            }}
            val image=image(InstallerImages.cgbi(cgbi(bytes,2,2))!!)
            repeat(2){y->repeat(2){x->assertEquals("filter=$filter",0x80ff0000.toInt(),pixel(image,x,y))}}
        }
    }
    @Test fun cgbiRejectsExcessInflatedBytesAndBadFilter() {
        reject {InstallerImages.cgbi(cgbi(ByteArray(6)))}
        reject {InstallerImages.cgbi(cgbi(byteArrayOf(5,0,0,0,0)))}
    }
    private fun resources():ByteArray {
        val image=png();val bytes=ByteArray(208+image.size)
        fun dir(p:Int,id:Int,target:Int){le(bytes,p+14,1,2);le(bytes,p+16,id.toLong());le(bytes,p+20,0x80000000L or target.toLong())}
        le(bytes,14,2,2);le(bytes,16,3);le(bytes,20,0x80000020L);le(bytes,24,14);le(bytes,28,0x80000050L)
        dir(32,1,112);dir(80,1,136)
        le(bytes,126,1,2);le(bytes,128,1033);le(bytes,132,160)
        le(bytes,150,1,2);le(bytes,152,1033);le(bytes,156,176)
        le(bytes,160,0x1000L+208);le(bytes,164,image.size.toLong())
        le(bytes,176,0x1000L+192);le(bytes,180,20)
        le(bytes,194,1,2);le(bytes,196,1,2);bytes[198]=1;bytes[199]=1;le(bytes,204,image.size.toLong());le(bytes,210,1,2)
        // Group is 6+14=20 bytes; payload starts after it.
        image.copyInto(bytes,208)
        // Use separate group location to avoid overlapping its icon id with the image.
        val full=bytes.copyOf(224+image.size);le(full,160,0x1000L+224);le(full,180,20)
        le(full,210,1,2);image.copyInto(full,224)
        return full
    }
    @Test fun peResolvesGroupAndLanguageResources() {assertEquals(0xffff0000.toInt(),color(WindowsInstallerIcons.resources(resources(),0x1000)))}
    @Test fun peRejectsCycleAndOutOfRangeData() {
        val bytes=resources();le(bytes,132,0x80000000L);reject {WindowsInstallerIcons.resources(bytes,0x1000)}
        val other=resources();le(other,160,0xffffff00);reject {WindowsInstallerIcons.resources(other,0x1000)}
    }
    @Test fun executableReadsOnlyHeaderAndResourceRegion()=runBlocking {
        val resource=resources();val bytes=ByteArray(512+resource.size);le(bytes,0,0x5a4d,2);le(bytes,60,64)
        le(bytes,64,0x4550);le(bytes,70,1,2);le(bytes,84,224,2);le(bytes,88,0x10b,2);le(bytes,180,16)
        le(bytes,200,0x1000);le(bytes,204,resource.size.toLong());le(bytes,324,0x1000);le(bytes,328,resource.size.toLong());le(bytes,332,512)
        resource.copyInto(bytes,512)
        var requested=0
        val reader=InstallerRangeReader(bytes.size.toLong(),{start,end->requested++;bytes.copyOfRange(start.toInt(),end.toInt()+1)})
        assertEquals(0xffff0000.toInt(),color(WindowsInstallerIcons.executable(reader)));assertEquals(4,requested)
    }
    @Test fun rangeReaderEnforcesBudgetAndExactLength()=runBlocking {
        val reader=InstallerRangeReader(1024,{_,_->byteArrayOf(0)},byteLimit=2,requestLimit=1)
        reader.read(0,1)
        reject { runBlocking {reader.read(1,1)} }
        reject { runBlocking {InstallerRangeReader(1,{_,_->byteArrayOf()}).read(0,1)} }
    }
    private fun msi(mini:Boolean):ByteArray {
        // Header, FAT, directory, optionally miniFAT, then icon stream.
        val icon=ico(png());val sectorCount=if(mini)4 else 10;val bytes=ByteArray((sectorCount+1)*512)
        byteArrayOf(-48,-49,17,-32,-95,-79,26,-31).copyInto(bytes)
        le(bytes,26,3,2);le(bytes,28,0xfffe,2);le(bytes,30,9,2);le(bytes,32,6,2);le(bytes,44,1);le(bytes,48,1);le(bytes,56,4096)
        le(bytes,60,if(mini)2 else 0xfffffffeL);le(bytes,64,if(mini)1 else 0);le(bytes,68,0xfffffffeL)
        repeat(109){le(bytes,76+it*4,0xffffffffL)};le(bytes,76,0)
        repeat(128){le(bytes,512+it*4,0xffffffffL)};le(bytes,512,0xfffffffdL);le(bytes,516,0xfffffffeL)
        val root=1024;bytes[root+66]=5;le(bytes,root+68,0xffffffffL);le(bytes,root+72,0xffffffffL);le(bytes,root+76,1)
        le(bytes,root+116,if(mini)3 else 0xfffffffeL);le(bytes,root+120,if(mini)512 else 0)
        val stream=root+128;bytes[stream+66]=2;le(bytes,stream+68,0xffffffffL);le(bytes,stream+72,0xffffffffL);le(bytes,stream+76,0xffffffffL)
        le(bytes,stream+116,if(mini)0 else 2);le(bytes,stream+120,if(mini)icon.size.toLong() else 4096)
        if(mini) {
            le(bytes,520,0xfffffffeL);le(bytes,524,0xfffffffeL)
            val n=(icon.size+63)/64;repeat(128){le(bytes,1536+it*4,0xffffffffL)}
            repeat(n){le(bytes,1536+it*4,if(it==n-1)0xfffffffeL else (it+1).toLong())};icon.copyInto(bytes,2048)
        } else {
            repeat(8){le(bytes,512+(it+2)*4,if(it==7)0xfffffffeL else (it+3).toLong())};icon.copyInto(bytes,1536)
        }
        return bytes
    }
    private suspend fun parseMsi(bytes:ByteArray)=WindowsInstallerIcons.msi(InstallerRangeReader(bytes.size.toLong(),{a,z->bytes.copyOfRange(a.toInt(),z.toInt()+1)}))
    @Test fun msiFindsMiniAndNormalIconStreams()=runBlocking {for(mini in listOf(true,false))assertEquals(0xffff0000.toInt(),color(parseMsi(msi(mini))))}
    @Test fun msiRejectsFatAndDirectoryCycles()=runBlocking {
        val bytes=msi(true);le(bytes,516,1);reject {runBlocking {parseMsi(bytes)}}
        val dir=msi(true);le(dir,1024+128+68,1);reject {runBlocking {parseMsi(dir)}}
    }
}
