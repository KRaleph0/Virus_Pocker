package com.viruspoker.net;

import android.content.Context;
import android.content.SharedPreferences;
import java.io.File;
import java.io.IOException;

/** 백업에서 제외한 인증 전용 저장소. 원래 설치 마커가 없으면 복원된 값을 폐기한다. */
final class SessionCredentialStorage implements SessionCredentials.Storage {
    private final SharedPreferences prefs;

    SessionCredentialStorage(Context context) {
        prefs = context.getSharedPreferences("vp_session_credentials", Context.MODE_PRIVATE);
        File marker = new File(context.getNoBackupFilesDir(), "session_credentials_v1");
        if (!marker.exists()) {
            prefs.edit().clear().commit();
            try {
                if (!marker.createNewFile()) throw new IOException();
            } catch (IOException ignored) {
                // 마커가 만들어지지 않으면 다음 실행에서도 기존 인증 정보를 버린다.
            }
        }
    }

    @Override public String read() { return prefs.getString("encrypted", null); }

    @Override public void write(String ciphertext) {
        if (!prefs.edit().putString("encrypted", ciphertext).commit()) {
            throw new IllegalStateException("로그인 정보를 안전하게 저장하지 못했습니다.");
        }
    }
}
