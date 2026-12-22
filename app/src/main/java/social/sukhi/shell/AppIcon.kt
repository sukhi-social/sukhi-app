package social.sukhi.shell

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager

/**
 * The home screen icon. Android has no call to change an app's icon, so the manifest holds one
 * launcher door (an activity-alias) per icon, and choosing one turns it on and the others off.
 * The launcher may take a moment to redraw, and some put the icon back in the app drawer.
 */
enum class AppIcon(val alias: String, val label: String, val ground: Long, val star: Long) {
    Orange(".IconOrange", "橙", 0xFFD9702B, 0xFFFFFFFF),
    Paper(".IconPaper", "紙", 0xFFFFFAF3, 0xFFA34D16),
    Night(".IconNight", "夜", 0xFF1F1915, 0xFFF0A56B);

    companion object {
        private fun name(ctx: Context, a: AppIcon) = ComponentName(ctx.packageName, "social.sukhi.shell" + a.alias)

        /** Which one is on now, read from the system (not a copy that could drift). */
        fun current(ctx: Context): AppIcon = entries.firstOrNull { a ->
            when (ctx.packageManager.getComponentEnabledSetting(name(ctx, a))) {
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED -> true
                PackageManager.COMPONENT_ENABLED_STATE_DEFAULT -> a == Orange // as the manifest has it
                else -> false
            }
        } ?: Orange

        fun choose(ctx: Context, to: AppIcon) {
            val pm = ctx.packageManager
            // the new one first, so there is never a moment with no icon at all
            pm.setComponentEnabledSetting(name(ctx, to), PackageManager.COMPONENT_ENABLED_STATE_ENABLED, PackageManager.DONT_KILL_APP)
            entries.filter { it != to }.forEach {
                pm.setComponentEnabledSetting(name(ctx, it), PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP)
            }
        }
    }
}
