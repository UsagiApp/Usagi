package org.draken.usagi.favourites.domain

sealed interface FavouriteScope {
	data object All : FavouriteScope

	data class Category(
		val id: Long,
	) : FavouriteScope

	data class SmartFolder(
		val id: Long,
	) : FavouriteScope
}

enum class FavouriteStage {
	ALL,
	NOT_STARTED,
	READING,
	WAITING,
	COMPLETED,
	NEEDS_REVIEW,
}

val FavouriteStage.requiresSourceRefresh: Boolean
	get() = this == FavouriteStage.WAITING || this == FavouriteStage.COMPLETED || this == FavouriteStage.NEEDS_REVIEW
