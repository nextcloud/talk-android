/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2024 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.nextcloud.talk.receivers

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.nextcloud.talk.services.CallForegroundService

class EndCallReceiver : BroadcastReceiver() {
    companion object {
        private val TAG = EndCallReceiver::class.simpleName
        const val END_CALL_ACTION = "com.nextcloud.talk.END_CALL"
    }

    override fun onReceive(context: Context?, intent: Intent?) {
        if (intent?.action == END_CALL_ACTION && context != null) {
            Log.i(TAG, "Received end call broadcast")
            try {
                context.startService(
                    Intent(context, CallForegroundService::class.java).setAction(CallForegroundService.ACTION_END_CALL)
                )
            } catch (e: IllegalStateException) {
                Log.w(TAG, "Ignoring end-call request while CallForegroundService is not running", e)
            }
        }
    }
}
