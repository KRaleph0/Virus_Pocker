package com.viruspoker.menu;

import android.app.Activity;
import android.os.CancellationSignal;
import android.util.Log;

import androidx.core.content.ContextCompat;
import androidx.credentials.ClearCredentialStateRequest;
import androidx.credentials.Credential;
import androidx.credentials.CredentialManager;
import androidx.credentials.CredentialManagerCallback;
import androidx.credentials.CustomCredential;
import androidx.credentials.GetCredentialRequest;
import androidx.credentials.GetCredentialResponse;
import androidx.credentials.exceptions.ClearCredentialException;
import androidx.credentials.exceptions.GetCredentialCancellationException;
import androidx.credentials.exceptions.GetCredentialException;
import androidx.credentials.exceptions.NoCredentialException;

import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption;
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential;
import com.viruspoker.BuildConfig;

import java.util.function.Consumer;

/**
 * "Google로 로그인" — 안드로이드 Credential Manager로 구글 계정을 고르게 해 ID 토큰을 받는다.
 * 토큰은 서버로 보내 검증한다 (앱은 이메일·이름 등을 읽지 않는다).
 */
final class GoogleLogin {
    private static final String TAG = "GoogleLogin";

    private GoogleLogin() {
    }

    static boolean configured() {
        return !BuildConfig.GOOGLE_WEB_CLIENT_ID.isEmpty();
    }

    /** 계정 선택 창을 띄운다. 성공하면 onToken(구글 ID 토큰), 실패·취소면 onError(안내 문구, 취소면 null). */
    static void signIn(Activity activity, Consumer<String> onToken, Consumer<String> onError) {
        if (!configured()) {
            onError.accept("구글 로그인이 아직 설정되지 않았습니다 (local.properties의 google.webClientId)");
            return;
        }
        GetCredentialRequest request = new GetCredentialRequest.Builder()
                .addCredentialOption(new GetSignInWithGoogleOption.Builder(BuildConfig.GOOGLE_WEB_CLIENT_ID).build())
                .build();
        CredentialManager.create(activity).getCredentialAsync(activity, request, new CancellationSignal(),
                ContextCompat.getMainExecutor(activity),
                new CredentialManagerCallback<GetCredentialResponse, GetCredentialException>() {
                    @Override
                    public void onResult(GetCredentialResponse response) {
                        Credential c = response.getCredential();
                        if (c instanceof CustomCredential
                                && GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL.equals(c.getType())) {
                            onToken.accept(GoogleIdTokenCredential.createFrom(c.getData()).getIdToken());
                        } else {
                            onError.accept("구글 계정 정보를 받지 못했습니다");
                        }
                    }

                    @Override
                    public void onError(GetCredentialException e) {
                        // 원인 확인용 (구글 쪽 등록 오류는 앱에 "취소"로 넘어오기도 한다 — logcat의 Auth 로그와 함께 본다)
                        Log.w(TAG, "구글 로그인 실패: " + e.getType() + " / " + e.getMessage());
                        if (e instanceof GetCredentialCancellationException) {
                            // 사용자가 닫았거나, 계정을 골랐는데 구글이 토큰을 주지 않음 — 둘 다 아무 반응 없어 보이지 않게 안내
                            onError.accept("로그인이 완료되지 않았습니다. 다시 시도하거나 게스트로 시작해 주세요");
                        } else if (e instanceof NoCredentialException) {
                            onError.accept("이 기기에 로그인된 구글 계정이 없습니다. 설정에서 계정을 추가해 주세요");
                        } else {
                            onError.accept("구글 로그인에 실패했습니다");
                        }
                    }
                });
    }

    /** 로그아웃 시 기기의 자동 계정 선택 상태도 지운다 (다음 로그인 때 계정을 다시 고르게). */
    static void clear(Activity activity) {
        CredentialManager.create(activity).clearCredentialStateAsync(new ClearCredentialStateRequest(),
                new CancellationSignal(), ContextCompat.getMainExecutor(activity),
                new CredentialManagerCallback<Void, ClearCredentialException>() {
                    @Override
                    public void onResult(Void unused) {
                    }

                    @Override
                    public void onError(ClearCredentialException e) {
                    }
                });
    }
}
