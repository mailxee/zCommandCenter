// Room's annotations, which the shared entity files carry; the web app has no database, so they do nothing.
package androidx.room

annotation class Entity(val tableName: String = "", val indices: Array<Index> = [], val foreignKeys: Array<ForeignKey> = [], val primaryKeys: Array<String> = [])
annotation class PrimaryKey(val autoGenerate: Boolean = false)
annotation class ColumnInfo(val name: String = "", val defaultValue: String = "", val index: Boolean = false)
annotation class Index(vararg val value: String, val unique: Boolean = false, val name: String = "")
annotation class ForeignKey(
    val entity: kotlin.reflect.KClass<*>, val parentColumns: Array<String> = [], val childColumns: Array<String> = [],
    val onDelete: Int = 1, val onUpdate: Int = 1, val deferred: Boolean = false,
) {
    companion object {
        const val NO_ACTION = 1
        const val RESTRICT = 2
        const val SET_NULL = 3
        const val SET_DEFAULT = 4
        const val CASCADE = 5
    }
}
annotation class DatabaseView(val value: String = "", val viewName: String = "")
annotation class Ignore
annotation class Embedded(val prefix: String = "")
