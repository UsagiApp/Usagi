package org.draken.usagi.core.ui.util

import android.app.Activity
import android.graphics.Bitmap
import android.os.Bundle
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.widget.ImageView
import androidx.core.app.ActivityCompat
import androidx.core.view.doOnPreDraw
import androidx.core.view.drawToBitmap
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import org.draken.usagi.core.ui.DefaultActivityLifecycleCallbacks
import java.util.WeakHashMap
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ActivityRecreationHandle
	@Inject
	constructor() : DefaultActivityLifecycleCallbacks {
		private val activities = WeakHashMap<Activity, Unit>()
		private var snapshot: Pair<Class<out Activity>, Bitmap>? = null

		override fun onActivityCreated(
			activity: Activity,
			savedInstanceState: Bundle?,
		) {
			activities[activity] = Unit
		}

		override fun onActivityStarted(activity: Activity) {
			val bmp = snapshot?.takeIf { it.first == activity.javaClass }?.second ?: return
			snapshot = null
			val decor = activity.window.decorView as? ViewGroup ?: return
			val overlay = ImageView(activity).apply { setImageBitmap(bmp) }
			decor.addView(overlay, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
			overlay.doOnPreDraw {
				overlay
					.animate()
					.alpha(0f)
					.setDuration(100L)
					.setInterpolator(DecelerateInterpolator())
					.withLayer()
					.withEndAction { decor.removeView(overlay) }
			}
		}

		override fun onActivityDestroyed(activity: Activity) {
			activities.remove(activity)
		}

		fun recreateAll() = resolve(activities.keys.toList())

		fun recreate(cls: Class<out Activity>) = resolve(activities.keys.filter { it.javaClass == cls })

		private fun resolve(targets: List<Activity>) {
			for (activity in targets) {
				if ((activity as? LifecycleOwner)?.lifecycle?.currentState?.isAtLeast(Lifecycle.State.STARTED) == true) {
					val decor = activity.window.decorView
					decor.doOnPreDraw {
						if (!activity.isFinishing && !activity.isDestroyed) {
							snapshot = runCatching { activity.javaClass to decor.drawToBitmap(Bitmap.Config.RGB_565) }.getOrNull()
							ActivityCompat.recreate(activity)
						}
					}
					decor.requestLayout()
				} else if (!activity.isFinishing && !activity.isDestroyed) {
					ActivityCompat.recreate(activity)
				}
			}
		}
	}
