package com.nabin.stardive.core.assistant

import android.content.Intent
import android.os.Bundle
import android.service.voice.VoiceInteractionService
import android.service.voice.VoiceInteractionSession
import android.service.voice.VoiceInteractionSessionService
import android.speech.RecognitionService
import com.nabin.stardive.MainActivity
import com.nabin.stardive.core.auth.AuthController
import com.nabin.stardive.core.auth.AuthGate
import com.nabin.stardive.core.auth.GateState
import com.nabin.stardive.core.speech.TalkSession
import com.nabin.stardive.shared.DiagnosticsLog

/**
 * Default-assistant support: lets Android list Stardive in
 * Default apps → Digital assistant app. Assist invocation (long-press
 * Home / corner swipe / power gesture, OEM-dependent; HyperOS uses
 * long-press Home or power) starts Talk immediately, respecting the
 * login gate — signed out opens the login screen instead.
 */
class StardiveVoiceInteractionService : VoiceInteractionService() {
    override fun onReady() {
        super.onReady()
        DiagnosticsLog.log("Voice interaction service ready (default assistant)")
    }
}

class StardiveVoiceSessionService : VoiceInteractionSessionService() {
    override fun onNewSession(args: Bundle?): VoiceInteractionSession =
        StardiveVoiceSession(this)
}

class StardiveVoiceSession(context: android.content.Context) :
    VoiceInteractionSession(context) {

    override fun onShow(args: Bundle?, showFlags: Int) {
        super.onShow(args, showFlags)
        // AssistStructure/extras: log presence only, never contents.
        DiagnosticsLog.log(
            "Assist invoked (flags=$showFlags, extras=${args?.keySet()?.size ?: 0})"
        )
        AuthController.init(context)
        val gate = AuthGate.evaluate(AuthController.currentUserInfo())
        if (gate != GateState.ALLOWED) {
            context.startActivity(
                Intent(context, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        } else {
            TalkSession.start(context)
        }
        hide()
    }
}

/** Recognition service component required by the voice-interaction
 *  meta-data. Stardive does its own recognition in TalkSession, so this
 *  stub reports unavailable to external callers honestly. */
class StardiveRecognitionService : RecognitionService() {
    override fun onStartListening(recognizerIntent: Intent?, listener: Callback?) {
        runCatching {
            listener?.error(android.speech.SpeechRecognizer.ERROR_CLIENT)
        }
    }
    override fun onCancel(listener: Callback?) {}
    override fun onStopListening(listener: Callback?) {}
}
