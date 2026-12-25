/*
 * Copyright (C) 2010 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.android.protips

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import android.view.View
import android.widget.RemoteViews
import com.freedevgraph.android.protips.R
import java.util.regex.Matcher
import java.util.regex.Pattern

/** Mister Widget appears on your home screen to provide helpful tips.  */
class ProtipWidget : AppWidgetProvider() {
    // initial appearance: eyes closed, no bubble
    private var mIconRes: Int = R.drawable.droidman_open
    private var mMessage = 0
    private var mTipSet = 0

    private var mWidgetManager: AppWidgetManager? = null
    private lateinit var mWidgetIds: IntArray
    private var mContext: Context? = null

    private lateinit var mTips: Array<CharSequence?>

    private fun setup(context: Context) {
        mContext = context
        mWidgetManager = AppWidgetManager.getInstance(context)
        mWidgetIds =
            mWidgetManager!!.getAppWidgetIds(ComponentName(context, ProtipWidget::class.java))

        val pref = context.getSharedPreferences(PREFS_NAME, 0)
        mMessage = pref.getInt(PREFS_TIP_NUMBER, 0)
        mTipSet = pref.getInt(PREFS_TIP_SET, 0)

        mTips =
            context.resources.getTextArray(if (mTipSet == 1) R.array.tips2 else R.array.tips)

        if (mMessage >= mTips.size) mMessage = 0
    }

    fun goodmorning() {
        mMessage = -1
        try {
            setIcon(R.drawable.droidman_down_closed)
            Thread.sleep(500)
            setIcon(R.drawable.droidman_down_open)
            Thread.sleep(200)
            setIcon(R.drawable.droidman_down_closed)
            Thread.sleep(100)
            setIcon(R.drawable.droidman_down_open)
            Thread.sleep(600)
        } catch (ex: InterruptedException) {
        }
        mMessage = 0
        mIconRes = R.drawable.droidman_open
        refresh()
    }

    override fun onReceive(context: Context, intent: Intent) {
        val result = goAsync()
        val worker: Runnable = object : Runnable {
            override fun run() {
                onReceiveAsync(context, intent)
                result.finish()
            }
        }
        mAsyncHandler.post(worker)
    }

    fun onReceiveAsync(context: Context, intent: Intent) {
        setup(context)

        val res = mContext!!.resources
        mTips = res.getTextArray(if (mTipSet == 1) R.array.tips2 else R.array.tips)

        if (intent.action == ACTION_NEXT_TIP) {
            mMessage = this.nextMessageIndex
            val pref = context.getSharedPreferences(PREFS_NAME, 0).edit()
            pref.putInt(PREFS_TIP_NUMBER, mMessage)
            pref.apply()
            refresh()
        } else if (intent.action == ACTION_POKE) {
            blink(intent.getIntExtra(EXTRA_TIMES, 1))
        } else if (intent.action == AppWidgetManager.ACTION_APPWIDGET_ENABLED) {
            goodmorning()
        } else if (intent.action == "android.provider.Telephony.SECRET_CODE") {
            Log.d("Protips", "ACHIEVEMENT UNLOCKED")
            mTipSet = 1 - mTipSet
            mMessage = 0

            val pref = context.getSharedPreferences(PREFS_NAME, 0).edit()
            pref.putInt(PREFS_TIP_NUMBER, mMessage)
            pref.putInt(PREFS_TIP_SET, mTipSet)
            pref.apply()

            mContext!!.startActivity(
                Intent(Intent.ACTION_MAIN)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                    .addCategory(Intent.CATEGORY_HOME)
            )

            val bcast = Intent(context, ProtipWidget::class.java)
            bcast.setAction(ACTION_POKE)
            bcast.putExtra(EXTRA_TIMES, 3)
            mContext!!.sendBroadcast(bcast)
        } else {
            mIconRes = R.drawable.droidman_open
            refresh()
        }
    }

    private fun refresh() {
        val rv = buildUpdate(mContext!!)
        for (i in mWidgetIds) {
            mWidgetManager!!.updateAppWidget(i, rv)
        }
    }

    private fun setIcon(resId: Int) {
        mIconRes = resId
        refresh()
    }

    private val nextMessageIndex: Int
        get() = (mMessage + 1) % mTips.size

    private fun blink(blinks: Int) {
        // don't blink if no bubble showing or if goodmorning() is happening
        var blinks = blinks
        if (mMessage < 0) return

        setIcon(R.drawable.droidman_closed)
        try {
            Thread.sleep(100)
            while (0 < --blinks) {
                setIcon(R.drawable.droidman_open)
                Thread.sleep(200)
                setIcon(R.drawable.droidman_closed)
                Thread.sleep(100)
            }
        } catch (ex: InterruptedException) {
        }
        setIcon(R.drawable.droidman_open)
    }

    fun buildUpdate(context: Context): RemoteViews {
        val updateViews = RemoteViews(
            context.packageName, R.layout.widget
        )

        // Action for tap on bubble
        var bcast = Intent(context, ProtipWidget::class.java)
        bcast.setAction(ACTION_NEXT_TIP)
        var pending = PendingIntent.getBroadcast(
            context, 0, bcast, PendingIntent.FLAG_UPDATE_CURRENT
        )
        updateViews.setOnClickPendingIntent(R.id.tip_bubble, pending)

        // Action for tap on android
        bcast = Intent(context, ProtipWidget::class.java)
        bcast.setAction(ACTION_POKE)
        bcast.putExtra(EXTRA_TIMES, 1)
        pending = PendingIntent.getBroadcast(
            context, 0, bcast, PendingIntent.FLAG_UPDATE_CURRENT
        )
        updateViews.setOnClickPendingIntent(R.id.bugdroid, pending)

        // Tip bubble text
        if (mMessage >= 0) {
            val parts: Array<String> = sNewlineRegex.split(this.mTips[mMessage], 2)
            val title: String = parts[0]
            var text = if (parts.size > 1) parts[1] else ""

            // Look for a callout graphic referenced in the text
            val m: Matcher = sDrawableRegex.matcher(text)
            if (m.find()) {
                val imageName = m.group(1)
                val resId = context.resources.getIdentifier(
                    imageName, null, context.packageName
                )
                updateViews.setImageViewResource(R.id.tip_callout, resId)
                updateViews.setViewVisibility(R.id.tip_callout, View.VISIBLE)
                text = m.replaceFirst("")
            } else {
                updateViews.setImageViewResource(R.id.tip_callout, 0)
                updateViews.setViewVisibility(R.id.tip_callout, View.GONE)
            }

            updateViews.setTextViewText(
                R.id.tip_message,
                text
            )
            updateViews.setTextViewText(
                R.id.tip_header,
                title
            )
            updateViews.setTextViewText(
                R.id.tip_footer,
                context.resources.getString(
                    R.string.pager_footer,
                    (1 + mMessage), mTips.size
                )
            )
            updateViews.setViewVisibility(R.id.tip_bubble, View.VISIBLE)
        } else {
            updateViews.setViewVisibility(R.id.tip_bubble, View.INVISIBLE)
        }

        updateViews.setImageViewResource(R.id.bugdroid, mIconRes)

        return updateViews
    }

    companion object {
        const val ACTION_NEXT_TIP: String = "com.android.misterwidget.NEXT_TIP"
        const val ACTION_POKE: String = "com.android.misterwidget.HEE_HEE"

        const val EXTRA_TIMES: String = "times"

        const val PREFS_NAME: String = "Protips"
        const val PREFS_TIP_NUMBER: String = "widget_tip"
        const val PREFS_TIP_SET: String = "widget_tip_set"

        private val sNewlineRegex: Pattern = Pattern.compile(" *\\n *")
        private val sDrawableRegex: Pattern = Pattern.compile(" *@(drawable/[a-z0-9_]+) *")

        private val mAsyncHandler: Handler

        init {
            val thr = HandlerThread("ProtipWidget async")
            thr.start()
            mAsyncHandler = Handler(thr.getLooper())
        }
    }
}
