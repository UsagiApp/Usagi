package org.draken.usagi.favourites.data

import androidx.sqlite.db.SupportSQLiteDatabase

const val ALL_FAVORITES_CATEGORY_ID = 0L

private const val INSERT_ALL_FAVORITES_CATEGORY =
	"INSERT INTO favourite_categories (category_id, created_at, sort_key, title, `order`, track, show_in_lib, deleted_at) " +
		"SELECT 0, 0, -1, '__all_favorites__', 'NEWEST', 0, 0, 0 " +
		"WHERE NOT EXISTS(SELECT 1 FROM favourite_categories WHERE category_id = 0)"

// "OR IGNORE" must not be used here: inside a trigger it is overridden by the conflict policy of the outer statement
private const val ADD_TO_ALL_FAVORITES =
	"WHEN NEW.category_id != 0 AND NEW.deleted_at = 0 BEGIN " +
		"$INSERT_ALL_FAVORITES_CATEGORY; " +
		"INSERT INTO favourites (manga_id, category_id, sort_key, pinned, created_at, deleted_at) " +
		"SELECT NEW.manga_id, 0, 0, NEW.pinned, NEW.created_at, 0 " +
		"WHERE NOT EXISTS(SELECT 1 FROM favourites WHERE manga_id = NEW.manga_id AND category_id = 0); " +
		"UPDATE favourites SET deleted_at = 0 WHERE manga_id = NEW.manga_id AND category_id = 0; END"

fun SupportSQLiteDatabase.createAllFavoritesInfrastructure() {
	execSQL(INSERT_ALL_FAVORITES_CATEGORY)
	execSQL(
		"INSERT OR IGNORE INTO favourites (manga_id, category_id, sort_key, pinned, created_at, deleted_at) " +
			"SELECT manga_id, 0, 0, MAX(pinned), MIN(created_at), 0 FROM favourites " +
			"WHERE category_id != 0 AND deleted_at = 0 GROUP BY manga_id",
	)
	execSQL("CREATE TRIGGER favourites_global_after_insert AFTER INSERT ON favourites $ADD_TO_ALL_FAVORITES")
	execSQL("CREATE TRIGGER favourites_global_after_recover AFTER UPDATE OF deleted_at ON favourites $ADD_TO_ALL_FAVORITES")
}
