package org.draken.usagi.tracker.ui.feed

import android.content.Context
import android.view.LayoutInflater
import com.hannesdorfmann.adapterdelegates4.ListDelegationAdapter
import com.hannesdorfmann.adapterdelegates4.dsl.adapterDelegateViewBinding
import org.draken.usagi.R
import org.draken.usagi.core.ui.dialog.buildAlertDialog
import org.draken.usagi.databinding.DialogUnfollowConfirmBinding
import org.draken.usagi.databinding.ItemUnfollowMangaBinding
import org.draken.usagi.tracker.ui.feed.model.FeedItem

fun showUnfollowConfirmDialog(
	context: Context,
	items: List<FeedItem>,
	onConfirm: () -> Unit,
) {
	val dialogBinding = DialogUnfollowConfirmBinding.inflate(LayoutInflater.from(context))
	val adapter =
		ListDelegationAdapter(
			adapterDelegateViewBinding<FeedItem, FeedItem, ItemUnfollowMangaBinding>(
				{ inflater, parent -> ItemUnfollowMangaBinding.inflate(inflater, parent, false) },
			) {
				bind {
					binding.imageViewCover.setImageAsync(item.imageUrl, item.manga.source)
					binding.textViewTitle.text = item.title
				}
			},
		)
	adapter.items = items
	dialogBinding.recyclerViewManga.adapter = adapter
	buildAlertDialog(context, isCentered = true) {
		setIcon(R.drawable.ic_eye_off)
		setTitle(R.string.unfollow)
		setMessage(R.string.unfollow_confirm_message)
		setView(dialogBinding.root)
		setNegativeButton(android.R.string.cancel, null)
		setPositiveButton(R.string.unfollow) { _, _ -> onConfirm() }
	}.show()
}
