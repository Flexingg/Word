package app.word.core.database.user

import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Migration test harness. It loads the exported schema JSON (core/database/schemas, wired as test assets) and
 * validates it against the current entities. When you bump [UserDatabase.VERSION], add the new Migration to
 * [UserDatabase.MIGRATIONS] and extend [migrateAll] with `helper.runMigrationsAndValidate(NAME, <new>, true, *MIGRATIONS)`.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class UserDatabaseMigrationTest {
    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        UserDatabase::class.java,
        emptyList(),
        FrameworkSQLiteOpenHelperFactory(),
    )

    @Test fun createsVersion1FromExportedSchema() {
        helper.createDatabase("migration-test", 1).use { db ->
            db.execSQL("INSERT INTO notes (id, kind, title, body_md, created, updated, deleted) VALUES ('a','free','t','b',1,1,0)")
        }
    }

    @Test fun migrateAll() {
        helper.createDatabase("migration-test-2", 1).close()
        helper.runMigrationsAndValidate("migration-test-2", UserDatabase.VERSION, true, *UserDatabase.MIGRATIONS).close()
    }
}
