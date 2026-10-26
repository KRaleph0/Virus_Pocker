package com.viruspoker.ai.wallet;

import android.content.Context;
import android.content.SharedPreferences;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

/**
 * 안드로이드 전용 {@code SharedPreferences} 기반 {@link WalletStorage} 구현체.
 *
 * <p>명세 6.4(백업 제외 및 복구)에 따라 두 가지 방어 계층을 함께 적용한다:</p>
 * <ol>
 *   <li>전용 파일명({@link #PREFS_NAME})을 사용하여 {@code backup_rules.xml} 및
 *       {@code data_extraction_rules.xml} 제외 규칙과 연동한다.</li>
 *   <li>OS 차원에서 클라우드 백업·기기 간 전송이 원천 제외되는 {@link Context#getNoBackupFilesDir()}에
 *       설치 고유 마커({@code install_id})를 기록하고 {@code SharedPreferences}의 마커와 대조하여,
 *       만약 백업 복원으로 {@code SharedPreferences}만 복제된 경우 즉시 감지해 초기화한다.</li>
 * </ol>
 */
public final class SharedPrefsWalletStorage implements WalletStorage {

    public static final String PREFS_NAME = "vp_ai_wallet_prefs";

    private static final String KEY_WALLET_ID = "wallet_id";
    private static final String KEY_WRAPPED_IV = "wrapped_device_key_iv";
    private static final String KEY_WRAPPED_CT = "wrapped_device_key_ct";
    private static final String KEY_INSTALL_MARKER = "no_backup_install_marker";
    private static final String NO_BACKUP_MARKER_FILE = "vp_ai_wallet_install.marker";

    private final SharedPreferences prefs;

    public SharedPrefsWalletStorage(Context context) {
        Context appCtx = context.getApplicationContext() != null
                ? context.getApplicationContext()
                : context;
        this.prefs = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        verifyNoBackupMarker(appCtx);
    }

    private void verifyNoBackupMarker(Context appCtx) {
        File noBackupDir = appCtx.getNoBackupFilesDir();
        if (noBackupDir == null) return;
        File markerFile = new File(noBackupDir, NO_BACKUP_MARKER_FILE);
        String fileMarker = readTextFile(markerFile);
        String prefMarker = prefs.getString(KEY_INSTALL_MARKER, null);

        if (fileMarker == null || fileMarker.isEmpty()) {
            // 새 기기 설치 또는 클라우드 백업 복원 직후(noBackupDir는 복원되지 않음)
            String newMarker = UUID.randomUUID().toString();
            writeTextFile(markerFile, newMarker);
            if (prefMarker != null) {
                // 이전 기기의 SharedPreferences가 백업에서 복원된 상태이므로 안전하게 초기화
                prefs.edit().clear().putString(KEY_INSTALL_MARKER, newMarker).apply();
            } else {
                prefs.edit().putString(KEY_INSTALL_MARKER, newMarker).apply();
            }
        } else if (!fileMarker.equals(prefMarker)) {
            prefs.edit().clear().putString(KEY_INSTALL_MARKER, fileMarker).apply();
        }
    }

    @Override
    public String getWalletId() {
        String id = prefs.getString(KEY_WALLET_ID, null);
        return (id != null && !id.trim().isEmpty()) ? id.trim() : null;
    }

    @Override
    public void setWalletId(String walletId) {
        if (walletId == null || walletId.trim().isEmpty()) {
            prefs.edit().remove(KEY_WALLET_ID).apply();
        } else {
            prefs.edit().putString(KEY_WALLET_ID, walletId.trim()).apply();
        }
    }

    @Override
    public KeyWrapper.WrappedKey loadWrappedKey() {
        String ivB64 = prefs.getString(KEY_WRAPPED_IV, null);
        String ctB64 = prefs.getString(KEY_WRAPPED_CT, null);
        if (ivB64 == null || ctB64 == null || ivB64.isEmpty() || ctB64.isEmpty()) {
            return null;
        }
        try {
            byte[] iv = AiBase64.decode(ivB64);
            byte[] ct = AiBase64.decode(ctB64);
            if (iv.length == 0 || ct.length == 0) {
                return null;
            }
            return new KeyWrapper.WrappedKey(iv, ct);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    @Override
    public void saveWrappedKey(KeyWrapper.WrappedKey wrappedKey) {
        if (wrappedKey == null) {
            prefs.edit()
                    .remove(KEY_WRAPPED_IV)
                    .remove(KEY_WRAPPED_CT)
                    .apply();
            return;
        }
        prefs.edit()
                .putString(KEY_WRAPPED_IV, AiBase64.encode(wrappedKey.iv))
                .putString(KEY_WRAPPED_CT, AiBase64.encode(wrappedKey.ciphertext))
                .apply();
    }

    @Override
    public void clear() {
        String marker = prefs.getString(KEY_INSTALL_MARKER, null);
        SharedPreferences.Editor editor = prefs.edit().clear();
        if (marker != null) {
            editor.putString(KEY_INSTALL_MARKER, marker);
        }
        editor.apply();
    }

    private static String readTextFile(File file) {
        if (!file.isFile()) return null;
        try (FileInputStream in = new FileInputStream(file)) {
            byte[] buf = new byte[(int) Math.min(file.length(), 256)];
            int read = in.read(buf);
            if (read <= 0) return null;
            return new String(buf, 0, read, StandardCharsets.UTF_8).trim();
        } catch (IOException e) {
            return null;
        }
    }

    private static void writeTextFile(File file, String content) {
        try (FileOutputStream out = new FileOutputStream(file, false)) {
            out.write(content.getBytes(StandardCharsets.UTF_8));
        } catch (IOException ignored) {
        }
    }

    @Override
    public String toString() {
        return "SharedPrefsWalletStorage{prefs=" + PREFS_NAME + ", hasWalletId=" + (getWalletId() != null) + "}";
    }
}
