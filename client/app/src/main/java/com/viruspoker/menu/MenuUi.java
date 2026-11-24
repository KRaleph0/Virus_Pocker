package com.viruspoker.menu;

import android.app.Activity;
import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;

import com.viruspoker.game.PixelUi;
import com.viruspoker.net.ServerConnection;

/** 메뉴·대기실 화면 공통: 전체 화면, 픽셀 배경 씌우기, 연결 상태 표시. */
public final class MenuUi {
    private MenuUi() {
    }

    public static void fullscreen(Activity a) {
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

    private static final int[] AVATAR_COLORS = {0xFFFFD54F, 0xFF69F0AE, 0xFF4FC3F7, 0xFFFF8A65, 0xFFBA68C8, 0xFFF06292};

    /** 이니셜 아바타: 닉네임 첫 글자, 닉네임마다 고정된 색. 구글 계정이면 초록 테두리. */
    public static void avatar(TextView v, String nickname, boolean google) {
        avatar(v, nickname, google, 6f);
    }

    /** 크기·모서리 반경 지정 이니셜 아바타 (프로필·전적 카드·상세 창·게임 결산 공용). */
    public static void avatar(TextView v, String nickname, boolean google, float cornerRadiusDp) {
        String nick = nickname == null ? "" : nickname.trim();
        v.setText(nick.isEmpty() ? "?" : new String(Character.toChars(nick.codePointAt(0))).toUpperCase());
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(AVATAR_COLORS[Math.floorMod(nick.hashCode(), AVATAR_COLORS.length)]);
        float d = v.getResources().getDisplayMetrics().density;
        bg.setCornerRadius(d * cornerRadiusDp);
        if (google) bg.setStroke(Math.max(1, (int) (d * 2)), 0xFF00AA83);
        v.setBackground(bg);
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

    /** 대기실(온라인·혼자 하기) 공통 좌석 카드. */
    static LinearLayout seatCard(Context c, String name, String tag, String status, int statusColor,
                                 PixelUi.SeatTone tone, float alpha) {
        return seatCard(c, name, tag, 0xFFFFD54F, status, statusColor, tone, alpha, 0);
    }

    /** 대기실 좌석 카드 (선택적 픽셀 초상 슬롯 및 성향 색상 지원). */
    static LinearLayout seatCard(Context c, String name, String tag, int tagColor, String status, int statusColor,
                                 PixelUi.SeatTone tone, float alpha, int portraitRes) {
        LinearLayout card = new LinearLayout(c);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setGravity(Gravity.CENTER);
        int vPad = dp(c, portraitRes != 0 ? 6 : 8);
        int hPad = dp(c, 5);
        card.setPadding(hPad, vPad, hPad, vPad);
        card.setAlpha(alpha);
        if (!PixelUi.apply(card, PixelUi.seat(c.getResources(), tone))) card.setBackgroundColor(0xE61E2A33);

        if (portraitRes != 0) {
            android.widget.ImageView portrait = new android.widget.ImageView(c);
            portrait.setScaleType(android.widget.ImageView.ScaleType.FIT_CENTER);
            android.graphics.drawable.Drawable crisp = PixelUi.pixelDrawable(c.getResources(), portraitRes);
            if (crisp != null) portrait.setImageDrawable(crisp);
            else portrait.setImageResource(portraitRes);
            LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(dp(c, 36), dp(c, 36));
            card.addView(portrait, plp);
        }

        float nameSp = portraitRes != 0 ? 14f : 15f;
        TextView n = cardText(c, name, nameSp, 0xFFFFFFFF);
        n.setTag(nameSp);
        PixelUi.boldText(n);
        n.setMaxLines(1);
        n.setEllipsize(TextUtils.TruncateAt.END);
        n.setIncludeFontPadding(false);
        if (portraitRes != 0) {
            LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            nlp.topMargin = dp(c, 4);
            card.addView(n, nlp);
        } else {
            card.addView(n);
        }

        if (!TextUtils.isEmpty(tag)) {
            float tagSp = portraitRes != 0 ? 11f : 12f;
            TextView t = cardText(c, tag, tagSp, tagColor);
            t.setTag(tagSp);
            t.setMaxLines(1);
            t.setEllipsize(TextUtils.TruncateAt.END);
            t.setIncludeFontPadding(false);
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            tlp.topMargin = dp(c, portraitRes != 0 ? 2 : 4);
            card.addView(t, tlp);
        }
        if (!TextUtils.isEmpty(status)) {
            float statusSp = portraitRes != 0 ? 11f : 12f;
            TextView s = cardText(c, status, statusSp, statusColor);
            s.setTag(statusSp);
            s.setMaxLines(1);
            s.setEllipsize(TextUtils.TruncateAt.END);
            s.setIncludeFontPadding(false);
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            slp.topMargin = dp(c, portraitRes != 0 ? 2 : 4);
            card.addView(s, slp);
        }
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(c, 132), LinearLayout.LayoutParams.MATCH_PARENT);
        lp.setMargins(dp(c, 3), 0, dp(c, 3), 0);
        card.setLayoutParams(lp);
        return card;
    }

    /**
     * 좌석 줄의 카드 폭을 줄 너비에 맞춘다: 6칸이 옆 스크롤 없이 한 화면에 다 보이게.
     * 넓은 화면에서는 원래 폭(132dp)을 넘지 않는다. 좌석을 다시 그린 뒤 부른다.
     */
    static void fitSeatRow(android.view.View scroll, LinearLayout row) {
        // 폭을 이미 알면 바로 맞춘다: 다음 프레임으로 미루면 넓은 카드로 한 번 그려졌다가 줄어들어 화면이 1프레임 뒤틀린다.
        // 화면이 처음 열려 아직 폭이 0이면 첫 배치가 끝난 뒤, 그리기 직전에 맞추고 그 프레임은 건너뛴다.
        if (scroll.getWidth() > 0) {
            applySeatWidth(scroll, row);
            return;
        }
        scroll.getViewTreeObserver().addOnPreDrawListener(new android.view.ViewTreeObserver.OnPreDrawListener() {
            @Override
            public boolean onPreDraw() {
                if (scroll.getWidth() <= 0) return true;
                scroll.getViewTreeObserver().removeOnPreDrawListener(this);
                return !applySeatWidth(scroll, row);  // 폭을 바꿨으면 이 프레임은 그리지 않고 다시 배치한다
            }
        });
    }

    /** 좌석 카드 폭과 내부 글자 크기를 줄 너비에 맞춘다. 하나라도 바꿨으면 true. */
    private static boolean applySeatWidth(android.view.View scroll, LinearLayout row) {
        int n = row.getChildCount();
        int avail = scroll.getWidth() - scroll.getPaddingLeft() - scroll.getPaddingRight();
        if (n == 0 || avail <= 0) return false;
        boolean changed = false;
        Context c = row.getContext();
        int margin = dp(c, 3);
        int w = Math.min(dp(c, 132), avail / n - margin * 2);
        for (int i = 0; i < n; i++) {
            android.view.View card = row.getChildAt(i);
            LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) card.getLayoutParams();
            if (lp.width != w) {
                lp.width = w;
                card.setLayoutParams(lp);
                changed = true;
            }
            if (card instanceof LinearLayout && fitSeatCardTexts((LinearLayout) card, w)) {
                changed = true;
            }
        }
        return changed;
    }

    /** 크게(1.15x) 배율 등으로 카드 폭이 좁아졌을 때 '+ NPC 추가'·성향·상태 문구가 말줄임되지 않게 자동 축소한다. */
    private static boolean fitSeatCardTexts(LinearLayout card, int cardWidthPx) {
        Context c = card.getContext();
        int innerW = cardWidthPx - card.getPaddingLeft() - card.getPaddingRight() - dp(c, 2);
        if (innerW <= 0) return false;
        android.util.DisplayMetrics dm = c.getResources().getDisplayMetrics();
        boolean changed = false;
        for (int i = 0; i < card.getChildCount(); i++) {
            View child = card.getChildAt(i);
            if (!(child instanceof TextView)) continue;
            Object tag = child.getTag();
            if (!(tag instanceof Float)) continue;
            TextView tv = (TextView) child;
            CharSequence text = tv.getText();
            if (TextUtils.isEmpty(text)) continue;
            float baseSp = (Float) tag;
            float basePx = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, baseSp, dm);
            float prevPx = tv.getTextSize();
            tv.setTextSize(TypedValue.COMPLEX_UNIT_PX, basePx);
            float measured = tv.getPaint().measureText(text.toString());
            float targetPx = basePx;
            if (measured > innerW) {
                float minPx = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, Math.min(baseSp, 9.5f), dm);
                targetPx = Math.max(minPx, basePx * (innerW / measured) * 0.98f);
            }
            if (Math.abs(targetPx - basePx) > 0.25f) {
                tv.setTextSize(TypedValue.COMPLEX_UNIT_PX, targetPx);
            }
            if (Math.abs(targetPx - prevPx) > 0.25f) {
                changed = true;
            }
        }
        return changed;
    }

    private static TextView cardText(Context c, String s, float sp, int color) {
        TextView tv = new TextView(c);
        tv.setText(s);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        tv.setTextColor(color);
        tv.setGravity(Gravity.CENTER);
        return tv;
    }

    static int dp(Context c, float v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, c.getResources().getDisplayMetrics());
    }
}
