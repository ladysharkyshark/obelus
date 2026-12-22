package io.github.ladysharkyshark.obelus

import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.drawable.Icon
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes

private const val EXTRA = "shortcut"

/** What the menu offers that opens by pressing and holding the app icon, in this order. */
enum class Shortcut(@StringRes val label: Int, @DrawableRes val icon: Int) {
    Continue(R.string.continue_playing, R.drawable.ic_shortcut_play),
    ShuffleSongs(R.string.shuffle_songs, R.drawable.ic_shortcut_shuffle),
    ShuffleFavorites(R.string.shuffle_favorites, R.drawable.ic_shortcut_favorite),
    Search(R.string.search, R.drawable.ic_shortcut_search);

    fun intent(context: Context): Intent =
        Intent(context, MainActivity::class.java).setAction(Intent.ACTION_VIEW).putExtra(EXTRA, name)

    companion object {
        /** Null if [intent] is a normal start, or one from the list of recent apps. */
        fun from(intent: Intent): Shortcut? {
            if (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return null
            return entries.find { it.name == intent.getStringExtra(EXTRA) }
        }
    }
}

/** A list in the manifest would need the application ID, which debug builds have another of. */
fun offerShortcuts(context: Context) {
    context.getSystemService(ShortcutManager::class.java).dynamicShortcuts =
        Shortcut.entries.map {
            ShortcutInfo.Builder(context, it.name)
                .setShortLabel(context.getString(it.label))
                .setIcon(Icon.createWithResource(context, it.icon))
                .setIntent(it.intent(context))
                .setRank(it.ordinal)
                .build()
        }
}
