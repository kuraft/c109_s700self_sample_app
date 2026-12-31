package com.kuraft.s700self.data.local

import android.content.Context
import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [ProductEntity::class, TransactionEntity::class],
    version = 5,
    autoMigrations = [AutoMigration(from = 1, to = 2), AutoMigration(from = 2, to = 3), AutoMigration(from = 4, to = 5)],
)
internal abstract class SelfRegisterDatabase : RoomDatabase() {
    abstract fun products(): ProductDao
    abstract fun transactions(): TransactionDao

    companion object {
        fun create(context: Context): SelfRegisterDatabase =
            Room.databaseBuilder(context.applicationContext, SelfRegisterDatabase::class.java, "s700self.db")
                .addMigrations(MIGRATION_3_4)
                .build()
    }
}

/**
 * The yes/no `featured` column becomes `featuredSlot` (0 = ①). Products that were recommended
 * take the slots in their list order, as the first screen showed them; past the 4th they stop being recommended.
 */
internal val MIGRATION_3_4 = object : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `products_new` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `priceYen` INTEGER NOT NULL, " +
                "`taxRatePercent` INTEGER NOT NULL, `featuredSlot` INTEGER, `sortOrder` INTEGER NOT NULL, PRIMARY KEY(`id`))",
        )
        db.execSQL(
            """
            INSERT INTO products_new (id, name, priceYen, taxRatePercent, featuredSlot, sortOrder)
            SELECT id, name, priceYen, taxRatePercent,
                   CASE WHEN featured = 1 AND rank < 4 THEN rank END,
                   sortOrder
            FROM (
                SELECT p.*, (
                    SELECT COUNT(*) FROM products q
                    WHERE q.featured = 1 AND (q.sortOrder < p.sortOrder
                        OR (q.sortOrder = p.sortOrder AND (q.name < p.name OR (q.name = p.name AND q.id < p.id))))
                ) AS rank
                FROM products p
            )
            """.trimIndent(),
        )
        db.execSQL("DROP TABLE products")
        db.execSQL("ALTER TABLE products_new RENAME TO products")
    }
}
