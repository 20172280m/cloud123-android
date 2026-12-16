package com.cloud123.app.data

/** API窗口为一基起点、排他终点；indices为零基编号，避免将本地记录当服务器事实。 */
object UploadPartWindow {
    const val BATCH_SIZE = 8
    const val CONCURRENCY = 2
    const val MAX_PARTS = 100_000
    data class Window(val start: Int, val endExclusive: Int, val indices: List<Int>)
    fun windows(total: Int, confirmed: Set<Int>, batchSize: Int = BATCH_SIZE): Sequence<Window> {
        require(total in 1..MAX_PARTS && batchSize in 1..1024)
        return sequence {
            var base = 0
            while (base < total) {
                val end = minOf(total, base + batchSize)
                val indices = (base until end).filterNot { it in confirmed }
                if (indices.isNotEmpty()) yield(Window(base + 1, end + 1, indices))
                base = end
            }
        }
    }
}

/** 写线程可并发汇报；完成片只计一次，重试清零该片，不累加重复发送的字节。 */
internal class UploadProgressTracker(private val size: Long, private val slice: Long, confirmed: Set<Int>) {
    data class Sample(val revision: Long, val bytes: Long, val completed: Int)
    private val done = confirmed.toMutableSet()
    private val inFlight = mutableMapOf<Int,Long>()
    private var revision = 0L
    private var completedBytes = confirmed.sumOf { length(it) }
    init { require(size>=0 && slice>0 && size/slice <= UploadPartWindow.MAX_PARTS) }
    private fun length(index: Int): Long {
        require(index>=0 && index.toLong() <= (if(size==0L)0 else (size-1)/slice))
        return minOf(slice,size-index.toLong()*slice)
    }
    @Synchronized fun progress(index: Int,bytes: Long): Sample {
        val length=length(index)
        if(index !in done)inFlight[index]=bytes.coerceIn(0,length)
        return sample()
    }
    @Synchronized fun complete(index: Int): Sample {
        val length=length(index);inFlight.remove(index)
        if(done.add(index))completedBytes+=length
        return sample()
    }
    @Synchronized fun snapshot(): Sample = sample()
    private fun sample() = Sample(++revision, (completedBytes+inFlight.values.sum()).coerceIn(0,size), done.size)
}
