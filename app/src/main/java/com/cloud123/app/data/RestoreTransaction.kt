package com.cloud123.app.data

/** 每个分区先取快照，任何写入失败则倒序回滚所有已尝试写入的分区（含失败分区）。 */
object RestoreTransaction {
    fun <T> apply(names: List<String>, read: (String) -> T, write: (String, T) -> Unit, replacements: Map<String, T>) {
        require(names.distinct().size == names.size && replacements.keys == names.toSet())
        val before = names.associateWith(read)
        val attempted = mutableListOf<String>()
        try {
            for (name in names) { attempted += name; write(name,replacements.getValue(name)) }
        } catch (error: Exception) {
            attempted.asReversed().forEach { name ->
                try { write(name,before.getValue(name)) }
                catch (rollback: Exception) { error.addSuppressed(rollback) }
            }
            throw error
        }
    }
}
