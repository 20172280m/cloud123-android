package com.cloud123.app.core

import com.cloud123.app.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FileTypeAssetsTest {

    @Test
    fun `视频按大类图标加后缀角标`() {
        val visual = fileVisualOf("流浪地球2.2023.2160p.HDR.mkv")
        assertEquals(R.drawable.ft_filetype_video, visual.icon)
        assertEquals("MKV", visual.badge)
        assertEquals(FileCategory.VIDEO, visual.category)
    }

    @Test
    fun `PDF 用专用图标且无角标`() {
        val visual = fileVisualOf("REFERENCE.pdf")
        assertEquals(R.drawable.ft_filetype_pdf, visual.icon)
        assertEquals("", visual.badge)
        assertEquals(FileCategory.PDF, visual.category)
    }

    @Test
    fun `FLAC 文件归类为音频并可走音乐播放器路由`() {
        assertEquals(FileCategory.AUDIO, fileCategoryOf("album.FLAC"))
        assertTrue(com.cloud123.app.data.music.MusicFormats.isAudio("album.FLAC"))
    }

    @Test
    fun `未知后缀落通用文件图标并显示大写后缀`() {
        val visual = fileVisualOf("foo.zzz")
        assertEquals(R.drawable.ft_filetype_file, visual.icon)
        assertEquals("ZZZ", visual.badge)
        assertEquals(FileCategory.OTHER, visual.category)
    }

    @Test
    fun `复合后缀按最长匹配`() {
        val visual = fileVisualOf("index.d.ts")
        assertTrue(visual.icon != 0)
        val compose = fileVisualOf("docker-compose.yml")
        assertEquals(R.drawable.ft_filetype_docker, compose.icon)
    }

    @Test
    fun `固定文件名命中专用图标`() {
        assertEquals(R.drawable.ft_filetype_license, fileVisualOf("LICENSE").icon)
        assertEquals(R.drawable.ft_filetype_docker, fileVisualOf("Dockerfile").icon)
    }

    @Test
    fun `无后缀未知名落通用文件且无角标`() {
        val visual = fileVisualOf("mysteryfile")
        assertEquals(R.drawable.ft_filetype_file, visual.icon)
        assertEquals("", visual.badge)
    }
}
