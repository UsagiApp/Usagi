package org.draken.usagi.tracker.ui.feed.adapter

import androidx.core.content.ContextCompat
import com.hannesdorfmann.adapterdelegates4.dsl.adapterDelegateViewBinding
import org.draken.usagi.R
import org.draken.usagi.core.ui.list.AdapterDelegateClickListenerAdapter
import org.draken.usagi.core.ui.list.OnListItemClickListener
import org.draken.usagi.core.util.ext.drawableStart
import org.draken.usagi.core.util.ext.getQuantityStringSafe
import org.draken.usagi.databinding.ItemFeedBinding
import org.draken.usagi.list.ui.model.ListModel
import org.draken.usagi.tracker.ui.feed.model.FeedItem

fun feedItemAD(clickListener: OnListItemClickListener<FeedItem>) =
	adapterDelegateViewBinding<FeedItem, ListModel, ItemFeedBinding>(
		{ inflater, parent -> ItemFeedBinding.inflate(inflater, parent, false) },
	) {
		val indicatorNew = ContextCompat.getDrawable(context, R.drawable.ic_new)

		AdapterDelegateClickListenerAdapter(this, clickListener).attach(itemView)

		bind {
			binding.imageViewCover.setImageAsync(item.imageUrl, item.manga.source)
			binding.textViewTitle.text = item.title
			binding.textViewSummary.text =
				context.resources.getQuantityStringSafe(
					R.plurals.new_chapters,
					item.count,
					item.count,
				)
			binding.textViewSummary.drawableStart =
				if (item.isNew) {
					indicatorNew
				} else {
					null
				}
		}
	}
