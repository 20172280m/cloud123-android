package com.cloud123.app.data

import org.junit.Assert.*
import org.junit.Test

class MacInstallerIconsTest {
    private fun entry(name:String)=RemoteZip.Entry(name,0,4,4,0)
    private fun plist(body:String)="""<?xml version="1.0"?><!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd"><plist version="1.0"><dict>$body</dict></plist>""".toByteArray()
    @Test fun xmlReadsDirectAndNestedIconNamesWithoutExternalDtd() {
        val bytes=plist("""<key>CFBundleIconFile</key><string>Custom&amp;Icon</string><key>CFBundleIcons</key><dict><key>CFBundlePrimaryIcon</key><dict><key>CFBundleIconFiles</key><array><string>Second</string></array></dict></dict>""")
        assertEquals(listOf("Custom&Icon","Second"),PlistIconNames.read(bytes))
    }
    @Test fun xmlSkipsTraversalNamesAndReadsUtf16() {
        val bytes=plist("""<key>CFBundleIconFile</key><string>../bad</string><key>CFBundleIconFiles</key><array><string>图标</string></array>""")
        assertEquals(listOf("图标"),PlistIconNames.read(bytes))
        assertEquals(listOf("图标"),PlistIconNames.read(byteArrayOf(-1,-2)+bytes.toString(Charsets.UTF_8).toByteArray(Charsets.UTF_16LE)))
    }
    @Test fun zipSelectionStaysInsideSelectedAppResources() {
        val info=entry("A.app/Contents/Info.plist");val good=entry("A.app/Contents/Resources/Custom.icns")
        assertEquals(good,MacInstallerIconPlan.icon(listOf(entry("B.app/Contents/Resources/Custom.icns"),info,good),info,plist("<key>CFBundleIconFile</key><string>Custom</string>")))
        assertEquals(info,MacInstallerIconPlan.plist(listOf(info,entry("A.app/Inner.app/Contents/Info.plist"))))
    }
    @Test fun binaryPlistReadsAsciiDictionary() {
        val key="CFBundleIconFile".toByteArray();val value="Icon".toByteArray()
        val objects=byteArrayOf(0xd1.toByte(),1,2,0x5f,0x10,key.size.toByte())+key+byteArrayOf(0x54)+value
        val tableOffset=8+objects.size;val trailer=ByteArray(32).also {it[6]=1;it[7]=1;it[15]=3;it[31]=tableOffset.toByte()}
        val bytes="bplist00".toByteArray()+objects+byteArrayOf(8,11,(8+6+key.size).toByte())+trailer
        assertEquals(listOf("Icon"),PlistIconNames.read(bytes))
    }
    @Test(expected=IllegalArgumentException::class) fun rejectsEntityDeclaration() {
        PlistIconNames.read("<!DOCTYPE plist [<!ENTITY x SYSTEM 'file:///etc/passwd'>]><plist><dict/></plist>".toByteArray())
    }
    @Test(expected=IllegalArgumentException::class) fun rejectsBinaryPlistSelfReference() {
        val objects=byteArrayOf(0xa1.toByte(),0);val trailer=ByteArray(32).also {it[6]=1;it[7]=1;it[15]=1;it[31]=10}
        PlistIconNames.read("bplist00".toByteArray()+objects+byteArrayOf(8)+trailer)
    }
}
