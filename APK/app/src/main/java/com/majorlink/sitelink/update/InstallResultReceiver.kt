package com.majorlink.sitelink.update

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** 패키지 설치 세션 콜백용 (결과 무시 — 시스템이 설치 UI 표시) */
class InstallResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context?, intent: Intent?) {
        // no-op
    }
}
