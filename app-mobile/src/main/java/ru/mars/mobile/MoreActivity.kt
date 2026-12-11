package ru.mars.mobile

import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.DrawableCompat

/**
 * Экран «Ещё» — все разделы, которых нет в нижнем баре (волна 38).
 *
 * Это ЗАМЕНА сетке «Разделы» на главной и приёмнику вкладки [NavBarTab.MORE]:
 * раньше «Ещё» открывало «Настройки» как самый общий раздел, а на главной
 * висела сетка из 12 плиток с дублями чата и музыки. Теперь состав один —
 * [MoreSectionsPolicy], и он не повторяет вкладки бара.
 *
 * Нижний бар рисуется и здесь (решение владельца: быстрый доступ на каждой
 * странице), активная вкладка — [NavBarTab.MORE].
 */
class MoreActivity : ComponentActivity() {

    private var navBar: BottomNavBar? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(buildView())
    }

    private fun buildView(): View {
        val dp = { v: Int -> MarsTheme.dp(this, v) }
        val parts = SectionScaffold.create(this, "Ещё", onRefresh = { recreate() })
        navBar = attachBottomNavBar(parts.root, AppDestination.SETTINGS) { tab ->
            when (tab) {
                NavBarTab.HOME -> finish()
                NavBarTab.CHAT -> {
                    startActivity(AppNavIntents.sessionListIntent(this))
                    finish()
                }
                NavBarTab.MUSIC -> {
                    startActivity(AppNavIntents.sectionIntent(this, AppDestination.MUSIC))
                    finish()
                }
                // Уже здесь: повторный тап по активной вкладке ничего не делает.
                NavBarTab.MORE -> Unit
            }
        }
        parts.progress.visibility = View.GONE

        val scroll = ScrollView(this).apply {
            isFillViewport = true
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(content, LinearLayout.LayoutParams(-1, -2))

        MoreSectionsPolicy.groups().forEach { (group, items) ->
            content.addView(groupHeader(group.title))
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = MarsTheme.card(
                    this@MoreActivity,
                    MarsTheme.SURFACE,
                    MarsTheme.RADIUS_PANEL_DP,
                )
            }
            items.forEachIndexed { index, destination ->
                card.addView(rowFor(destination, showDivider = index < items.lastIndex))
            }
            content.addView(card, LinearLayout.LayoutParams(-1, -2).apply {
                bottomMargin = dp(MarsTheme.SPACE_LG_DP)
            })
        }
        content.addView(View(this), LinearLayout.LayoutParams(1, dp(MarsTheme.SPACE_LG_DP)))
        parts.content.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        return parts.root
    }

    private fun groupHeader(title: String): TextView = TextView(this).apply {
        text = title
        textSize = MarsTheme.TEXT_LABEL_SP
        setTextColor(MarsTheme.TEXT_MUTED)
        typeface = Typeface.DEFAULT_BOLD
        letterSpacing = 0.04f
        setPadding(0, MarsTheme.dp(this@MoreActivity, MarsTheme.SPACE_SM_DP),
            0, MarsTheme.dp(this@MoreActivity, MarsTheme.SPACE_SM_DP))
    }

    /**
     * Строка раздела: иконка, название, пояснение, шеврон.
     *
     * Тап-цель — вся строка (не только текст): высота не меньше
     * [MarsTheme.TOUCH_TARGET_DP], а шеврон справа читается как «откроется
     * экран», а не «переключатель».
     */
    private fun rowFor(destination: AppDestination, showDivider: Boolean): View {
        val dp = { v: Int -> MarsTheme.dp(this, v) }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isClickable = true
            isFocusable = true
            contentDescription = "${destination.title}. ${MoreSectionsPolicy.subtitleOf(destination)}"
            setPadding(dp(MarsTheme.SPACE_MD_DP), dp(MarsTheme.SPACE_MD_DP),
                dp(MarsTheme.SPACE_MD_DP), dp(MarsTheme.SPACE_MD_DP))
            minimumHeight = dp(MarsTheme.TOUCH_TARGET_DP)
            background = MarsTheme.button(this@MoreActivity, MarsTheme.SURFACE, MarsTheme.RADIUS_CARD_DP)
            setOnClickListener {
                startActivity(
                    AppNavIntents.sectionIntent(this@MoreActivity, destination),
                )
            }
        }
        val iconKey = AppSectionsPolicy.iconKeyFor(destination)
        val iconRes = resources.getIdentifier(iconKey, "drawable", packageName)
            .takeIf { it != 0 } ?: R.drawable.mars_planet
        val icon = android.widget.ImageView(this).apply {
            setImageDrawable(ContextCompat.getDrawable(this@MoreActivity, iconRes))
            imageTintList = android.content.res.ColorStateList.valueOf(MarsTheme.TEXT_MUTED)
        }
        row.addView(icon, LinearLayout.LayoutParams(dp(22), dp(22)))

        val texts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        texts.addView(TextView(this).apply {
            text = destination.title
            textSize = MarsTheme.TEXT_BODY_SP
            setTextColor(MarsTheme.TEXT_STRONG)
            typeface = Typeface.DEFAULT_BOLD
            isSingleLine = true
            ellipsize = android.text.TextUtils.TruncateAt.END
        })
        texts.addView(TextView(this).apply {
            text = MoreSectionsPolicy.subtitleOf(destination)
            textSize = MarsTheme.TEXT_CAPTION_SP
            setTextColor(MarsTheme.TEXT_MUTED)
            isSingleLine = true
            ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(0, dp(2), 0, 0)
        })
        row.addView(texts, LinearLayout.LayoutParams(0, -2, 1f).apply {
            marginStart = dp(MarsTheme.SPACE_MD_DP)
        })

        val chevron = android.widget.ImageView(this).apply {
            setImageDrawable(ContextCompat.getDrawable(this@MoreActivity, R.drawable.ic_arrow_forward))
            imageTintList = android.content.res.ColorStateList.valueOf(MarsTheme.TEXT_MUTED)
            alpha = 0.6f
        }
        row.addView(chevron, LinearLayout.LayoutParams(dp(18), dp(18)))

        if (!showDivider) return row
        val wrap = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        wrap.addView(row, LinearLayout.LayoutParams(-1, -2))
        wrap.addView(View(this).apply {
            setBackgroundColor(MarsTheme.DIVIDER)
        }, LinearLayout.LayoutParams(-1, dp(1)).apply {
            marginStart = dp(MarsTheme.SPACE_MD_DP + 22 + MarsTheme.SPACE_MD_DP)
        })
        return wrap
    }
}
