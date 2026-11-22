package com.viruspoker.menu;

import android.os.Bundle;
import android.util.TypedValue;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import com.viruspoker.R;
import com.viruspoker.game.PixelUi;

/**
 * 크레딧: 게임에 쓴 외부 에셋과 표기 조건, 오마주. 만든 사람(팀) 항목은 나중에 더한다.
 * 라이선스 원문은 client/licenses, 유료 팩에서 쓰는 파일 목록은 client/*-assets.txt.
 */
public class CreditsActivity extends AppCompatActivity {
    /** {이름, 만든 곳, 라이선스·조건} */
    private static final String[][] ASSETS = {
            {"Pixel UI & HUD", "Dead Revolver", "구매 에셋"},
            {"Super Pixel Effects Gigapack", "unTied Games", "구매 에셋"},
            {"Pixelart App Icons v5", "ReffPixels", "비상업 개인 용도"},
            {"갈무리(Galmuri) 폰트", "quiple", "SIL Open Font License 1.1"},
            {"Lobe Icons", "LobeHub", "MIT License"},
            {"Simple Icons", "Simple Icons 기여자", "CC0 1.0"},
            {"Adventure Music Collection Pack 1 (배경음)", "ansimuz", "개인·상업 사용 및 수정 허용"},
            {"400+ Sounds Pack (효과음)", "Chequered Ink", "CC0 1.0"},
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_credits);
        MenuUi.fullscreen(this);

        PixelUi.boldText(findViewById(R.id.title));
        MenuUi.panel(findViewById(R.id.panel), PixelUi.PanelTone.BLUE);
        findViewById(R.id.btnBack).setOnClickListener(v -> finish());

        LinearLayout list = findViewById(R.id.creditList);
        list.addView(section("에셋", 0));
        for (String[] asset : ASSETS) {
            TextView name = text(asset[0], 16, 0xFFFFFFFF, 10);
            PixelUi.boldText(name);
            list.addView(name);
            list.addView(text(asset[1] + " · " + asset[2], 12, 0xFFB0BEC5, 2));
        }
        list.addView(section("오마주", 20));
        TextView memz = text("MEMZ 카드 그림", 16, 0xFFFFFFFF, 10);
        PixelUi.boldText(memz);
        list.addView(memz);
        list.addView(text("Nyan Cat 오마주 (MEMZ가 띄우는 냥캣에서 따옴)", 12, 0xFFB0BEC5, 2));
        list.addView(text("AI 모델 아이콘은 모델 구분용이며, 각 명칭과 상표는 해당 권리자에게 있습니다.",
                11, 0xFF78909C, 18));
    }

    private TextView section(String label, float marginTopDp) {
        TextView tv = text(label, 13, 0xFFFFD54F, marginTopDp);
        PixelUi.boldText(tv);
        return tv;
    }

    private TextView text(String s, float sp, int color, float marginTopDp) {
        TextView tv = new TextView(this);
        tv.setText(s);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        tv.setTextColor(color);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, marginTopDp,
                getResources().getDisplayMetrics());
        tv.setLayoutParams(lp);
        return tv;
    }
}
