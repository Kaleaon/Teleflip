package com.teleflip.app.ui

import android.content.Context
import android.util.AttributeSet
import android.widget.ScrollView

class MaxHeightScrollView
    @JvmOverloads
    constructor(
        context: Context,
        attrs: AttributeSet? = null,
        defStyleAttr: Int = android.R.attr.scrollViewStyle,
    ) : ScrollView(context, attrs, defStyleAttr) {
        var maxHeightPx: Int = Int.MAX_VALUE
            set(value) {
                if (field != value) {
                    field = value
                    requestLayout()
                }
            }

        override fun onMeasure(
            widthMeasureSpec: Int,
            heightMeasureSpec: Int,
        ) {
            val boundedHeightSpec =
                if (maxHeightPx in 1 until Int.MAX_VALUE) {
                    val mode = MeasureSpec.getMode(heightMeasureSpec)
                    val size = MeasureSpec.getSize(heightMeasureSpec)
                    val cappedSize =
                        if (mode == MeasureSpec.UNSPECIFIED) {
                            maxHeightPx
                        } else {
                            size.coerceAtMost(maxHeightPx)
                        }
                    MeasureSpec.makeMeasureSpec(cappedSize, MeasureSpec.AT_MOST)
                } else {
                    heightMeasureSpec
                }
            super.onMeasure(widthMeasureSpec, boundedHeightSpec)
        }
    }
