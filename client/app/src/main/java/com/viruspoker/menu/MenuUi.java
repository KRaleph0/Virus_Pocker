package com.viruspoker.menu;

import android.app.Activity;
import android.view.View;
import android.widget.Button;
import android.widget.TextView;

import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;

import com.viruspoker.game.PixelUi;
import com.viruspoker.net.ServerConnection;

/** 메뉴·대기실 화면 공통: 전체 화면, 픽셀 배경 씌우기, 연결 상태 표시. */
final class MenuUi {
    private MenuUi() {
    }

    static void fullscreen(Activity a) {
        WindowInsetsControllerCompat c = WindowCompat.getInsetsController(a.getWindow(), a.getWindow().getDecorView());
        c.hide(WindowInsetsCompat.Type.systemBars());
        c.setSystemBarsBehavior(WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
        ViewCompat.setOnApplyWindowInsetsListener(a.findViewById(android.R.id.content), (v, insets) -> {
            Insets cut = insets.getInsets(WindowInsetsCompat.Type.displayCutout());
            v.setPadding(cut.left, cut.top, cut.right, cut.bottom);
            return insets;
        });
    }

    static void button(Button b, PixelUi.Tone tone) {
        PixelUi.apply(b, PixelUi.button(b.getResources(), tone));
    }

    static void panel(View v, PixelUi.PanelTone tone) {
        PixelUi.apply(v, PixelUi.panel(v.getResources(), tone));
    }

    static void banner(TextView v) {
        PixelUi.apply(v, PixelUi.banner(v.getResources(), false));
    }

    static void showConnection(TextView status, ServerConnection conn) {
        switch (conn.state()) {
            case CONNECTED:
                status.setText("● 접속됨");
                status.setTextColor(0xFF69F0AE);
                break;
            case CONNECTING:
                status.setText("○ 연결 중…");
                status.setTextColor(0xFFFFD54F);
                break;
            default:
                status.setText(conn.wasReplaced() ? "다른 기기에서 접속해 연결이 끊겼습니다" : "○ 오프라인");
                status.setTextColor(0xFFFF5252);
                break;
        }
    }
}
