package org.draken.usagi.core.db

import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.draken.usagi.core.db.migrations.Migration28To29
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MangaDatabaseTest {
	@get:Rule
	val helper: MigrationTestHelper =
		MigrationTestHelper(
			InstrumentationRegistry.getInstrumentation(),
			MangaDatabase::class.java,
		)

	private val migrations = getDatabaseMigrations(InstrumentationRegistry.getInstrumentation().targetContext)

	@Test
	fun versions() {
		assertEquals(1, migrations.first().startVersion)
		repeat(migrations.size) { i ->
			assertEquals(i + 1, migrations[i].startVersion)
			assertEquals(i + 2, migrations[i].endVersion)
		}
		assertEquals(DATABASE_VERSION, migrations.last().endVersion)
	}

	@Test
	fun migrateAll() {
		helper.createDatabase(TEST_DB, 1).close()
		for (migration in migrations) {
			helper
				.runMigrationsAndValidate(
					TEST_DB,
					migration.endVersion,
					true,
					migration,
				).close()
		}
	}

	@Test
	fun prePopulate() {
		val resources = InstrumentationRegistry.getInstrumentation().targetContext.resources
		helper.createDatabase(TEST_DB, DATABASE_VERSION).use {
			DatabasePrePopulateCallback(resources).onCreate(it)
		}
	}

	@Test
	fun migrate28To29AddsSmartFoldersAndGlobalMembership() {
		helper.createDatabase(TEST_DB_28_29, 28).use { database ->
			database.insertManualFavorite()
		}

		helper.runMigrationsAndValidate(TEST_DB_28_29, 29, true, Migration28To29()).use { database ->
			val global = "SELECT COUNT(*) FROM favourites WHERE manga_id = 1 AND category_id = 0 AND deleted_at = 0"
			database.assertCount(0, "SELECT COUNT(*) FROM smart_folders")
			database.assertCount(2, "SELECT COUNT(*) FROM favourite_categories")
			database.assertCount(1, global)
			database.execSQL("UPDATE favourites SET deleted_at = 20 WHERE manga_id = 1 AND category_id = 1")
			database.assertCount(1, global)
			database.execSQL("DELETE FROM favourites WHERE category_id = 0")
			database.execSQL("UPDATE favourites SET deleted_at = 0 WHERE manga_id = 1 AND category_id = 1")
			database.assertCount(1, global)
		}
	}

	private fun SupportSQLiteDatabase.insertManualFavorite() {
		insertCategory()
		execSQL(
			"INSERT INTO manga " +
				"(manga_id, title, alt_title, url, public_url, rating, nsfw, content_rating, cover_url, large_cover_url, state, author, source) " +
				"VALUES (1, 'Manga', NULL, 'url', 'public', 0.5, 0, NULL, '', NULL, 'ONGOING', NULL, 'source-a')",
		)
		execSQL(
			"INSERT INTO favourites (manga_id, category_id, sort_key, pinned, created_at, deleted_at) " +
				"VALUES (1, 1, 0, 0, 10, 0)",
		)
	}

	private fun SupportSQLiteDatabase.insertCategory() {
		execSQL(
			"INSERT INTO favourite_categories " +
				"(category_id, created_at, sort_key, title, `order`, track, show_in_lib, deleted_at) " +
				"VALUES (1, 10, 0, 'Read later', 'NEWEST', 1, 1, 0)",
		)
	}

	private fun SupportSQLiteDatabase.assertCount(
		expected: Int,
		query: String,
	) {
		query(query).use { cursor ->
			assertTrue(query, cursor.moveToFirst())
			assertEquals(query, expected, cursor.getInt(0))
		}
	}

	private companion object {
		const val TEST_DB = "test-db"
		const val TEST_DB_28_29 = "test-db-28-29"
	}
}
