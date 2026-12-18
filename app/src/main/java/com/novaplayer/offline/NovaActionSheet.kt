package com.novaplayer.offline

import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/**
 * Lightweight iOS-inspired bottom action sheet.
 * Uses framework views only so the app stays small and works offline.
 */
internal object NovaActionSheet {
    data class Action(
        val title: String,
        val subtitle: String? = null,
        val selected: Boolean = false,
        val destructive: Boolean = false,
        val onClick: () -> Unit
    )

    fun show(
        context: Context,
        title: String,
        subtitle: String? = null,
        actions: List<Action>,
        cancelLabel: String = "Tutup"
    ) {
        val dialog = Dialog(context)
        val outer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(context, 12), dp(context, 10), dp(context, 12), dp(context, 12))
            background = rounded(Color.rgb(18, 21, 31), dp(context, 26))
        }

        val handle = TextView(context).apply {
            background = rounded(Color.rgb(83, 88, 105), dp(context, 8))
        }
        outer.addView(handle, LinearLayout.LayoutParams(dp(context, 38), dp(context, 4)).apply {
            gravity = Gravity.CENTER
            bottomMargin = dp(context, 14)
        })

        val heading = TextView(context).apply {
            text = title
            textSize = 17f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(context, 8), dp(context, 4), dp(context, 8), dp(context, 2))
        }
        outer.addView(heading)

        if (!subtitle.isNullOrBlank()) {
            outer.addView(TextView(context).apply {
                text = subtitle
                textSize = 12f
                gravity = Gravity.CENTER
                setTextColor(Color.rgb(157, 164, 182))
                setPadding(dp(context, 10), dp(context, 2), dp(context, 10), dp(context, 12))
            })
        } else {
            outer.addView(TextView(context).apply { text = ""; setPadding(0, 0, 0, dp(context, 8)) })
        }

        val scroll = ScrollView(context).apply { isFillViewport = false }
        val list = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(Color.rgb(29, 33, 46), dp(context, 17))
            clipToOutline = true
        }

        actions.forEachIndexed { index, action ->
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(context, 17), dp(context, 12), dp(context, 17), dp(context, 12))
                isClickable = true
                isFocusable = true
                background = android.util.TypedValue().let {
                    context.theme.resolveAttribute(android.R.attr.selectableItemBackground, it, true)
                    context.getDrawable(it.resourceId)
                }
                setOnClickListener {
                    dialog.dismiss()
                    action.onClick()
                }
            }
            val titleRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val mainTitle = TextView(context).apply {
                text = action.title
                textSize = 15f
                setTextColor(
                    when {
                        action.destructive -> Color.rgb(255, 111, 122)
                        action.selected -> Color.rgb(203, 184, 255)
                        else -> Color.WHITE
                    }
                )
                typeface = if (action.selected) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            }
            titleRow.addView(mainTitle, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            if (action.selected) {
                titleRow.addView(TextView(context).apply {
                    text = "✓"
                    textSize = 17f
                    setTextColor(Color.rgb(196, 181, 253))
                    typeface = Typeface.DEFAULT_BOLD
                })
            }
            row.addView(titleRow)
            if (!action.subtitle.isNullOrBlank()) {
                row.addView(TextView(context).apply {
                    text = action.subtitle
                    textSize = 11f
                    setTextColor(Color.rgb(146, 153, 173))
                    setPadding(0, dp(context, 3), 0, 0)
                })
            }
            list.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            if (index < actions.lastIndex) {
                list.addView(android.view.View(context).apply {
                    setBackgroundColor(Color.rgb(49, 54, 69))
                }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(context, 1)))
            }
        }
        scroll.addView(list)
        val scrollHeight = dp(context, (64 * actions.size).coerceAtLeast(1).coerceAtMost(440))
        outer.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, scrollHeight).apply {
            topMargin = dp(context, 4)
        })

        val cancel = TextView(context).apply {
            text = cancelLabel
            textSize = 15f
            gravity = Gravity.CENTER
            setTextColor(Color.rgb(196, 181, 253))
            typeface = Typeface.DEFAULT_BOLD
            background = rounded(Color.rgb(37, 42, 57), dp(context, 16))
            setPadding(dp(context, 14), dp(context, 14), dp(context, 14), dp(context, 14))
            setOnClickListener { dialog.dismiss() }
        }
        outer.addView(cancel, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(context, 9)
        })

        dialog.setContentView(outer)
        dialog.setCancelable(true)
        dialog.setCanceledOnTouchOutside(true)
        dialog.window?.apply {
            setBackgroundDrawableResource(android.R.color.transparent)
            setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT)
            setGravity(Gravity.BOTTOM)
            addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            attributes = attributes.apply { dimAmount = 0.58f }
        }
        dialog.show()
        dialog.window?.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT)
        dialog.window?.setGravity(Gravity.BOTTOM)
    }

    private fun rounded(color: Int, radius: Int): GradientDrawable =
        GradientDrawable().apply {
            setColor(color)
            cornerRadius = radius.toFloat()
        }

    private fun dp(context: Context, value: Int): Int =
        (value * context.resources.displayMetrics.density).toInt()
}
