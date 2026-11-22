package com.viruspoker.game;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.DashPathEffect;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;

import java.util.Random;

/**
 * 테이블탑 시뮬레이터처럼 "의자에 앉아 내려다본" 실물 테이블.
 *
 * 테이블을 바닥 평면 위의 둥근 직사각형(가로 X ∈ [-1, 1], 깊이 Z ∈ [Z_NEAR, Z_FAR])으로 두고
 * 원근 투영(x = cx + fx·X/Z, y = yH + fy/Z)으로 그린다. 그래서 먼 쪽은 좁고 테두리가 얇으며,
 * 가까운 쪽은 넓게 벌어져 화면 아래로 빠져나간다. 나무 테두리 → 안쪽 그림자 → 천 펠트 → 위 조명 순으로 쌓는다.
 * 화면 전체(16:9 안전영역 바깥 포함)에 깔리며, 좌표는 이 드로어블 기준 px.
 */
public class TableMatDrawable extends Drawable {
    // 깊이 범위: 가까운 테두리는 화면 아래 밖, 먼 테두리는 위쪽 HUD 바로 아래
    private static final float Z_NEAR = 1.0f;
    private static final float Z_FAR = 2.7f;
    private static final float FAR_Y = 0.115f;   // 먼 테두리 바깥선 높이 (h 비율)
    private static final float NEAR_Y = 1.10f;   // 가까운 테두리 높이 (화면 밖)
    private static final float FAR_HALF = 0.315f; // 먼 테두리 반폭 (w 비율)
    private static final float CORNER = 0.30f;   // 모서리 반지름 (월드 단위)
    private static final float RIM = 0.13f;     // 나무 테두리 폭 (월드 단위)

    private static final int[] FELT = {0xFF1F4A5C, 0xFF153646, 0xFF0D2230, 0xFF081620};
    private static final float[] FELT_STOPS = {0f, 0.35f, 0.75f, 1f};

    private final float density;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path rimPath = new Path();
    private final Path feltPath = new Path();
    private final Path tmp = new Path();
    private final DashPathEffect dash;
    private final Bitmap noise;
    private Shader roomShader, lampShader, woodShader, feltShader, noiseShader, shadeShader;
    private int lastW = -1, lastH = -1;
    private float lastArenaY = -1f;
    private float arenaCenterY = -1f;
    // 좌석 기준점 (px). 먼 테두리·옆 테두리가 좌석 한가운데 밑을 지나가게 원근을 맞춘다. 음수면 기본값
    private float seatFarY = -1f, seatSideY = -1f, seatSideX = -1f;

    // 투영 계수 (draw마다 화면 크기로 정한다)
    private float cx, fx, fy, yH;
    /** 관전 시점 전환용 3D 테이블 평면 회전 각도(도). 0°/±90°/±180°에서 원래 직사각형과 1px 오차 없이 일치한다. */
    private float tableYawDeg = 0f;
    private float yawCos = 1f, yawSin = 0f;
    private float projX, projY;
    private final Matrix noiseMatrix = new Matrix();

    public TableMatDrawable(Context context, int baseColor) {
        this.density = context.getResources().getDisplayMetrics().density;
        dash = new DashPathEffect(new float[]{7f * density, 6f * density}, 0f);
        noise = makeNoise(96);
    }

    /** 관전 시점 전환 시 테이블을 3D 바닥 평면에서 회전시킬 각도(도)를 설정한다. */
    public void setTableYawDeg(float deg) {
        if (Math.abs(this.tableYawDeg - deg) < 0.01f) return;
        this.tableYawDeg = deg;
        double rad = Math.toRadians(deg);
        this.yawCos = (float) Math.cos(rad);
        this.yawSin = (float) Math.sin(rad);
        invalidateSelf();
    }

    public float getTableYawDeg() {
        return tableYawDeg;
    }

    /** 중앙 패널 정중앙 y(이 드로어블 좌표, px). 조명과 가운데 원이 이 높이에 맞춰진다. */
    public void setArenaCenterY(float centerY) {
        if (Math.abs(this.arenaCenterY - centerY) >= 0.5f) {
            this.arenaCenterY = centerY;
            invalidateSelf();
        }
    }

    /**
     * 상대 좌석이 테이블 가장자리에 앉도록 테두리 위치를 맞춘다.
     * @param farY  가장 위 좌석의 가운데 y — 먼 테두리가 여기를 지난다
     * @param sideY 옆(왼쪽) 좌석의 가운데 y, 옆 좌석이 없으면 음수
     * @param sideX 옆(왼쪽) 좌석의 가운데 x — 옆 테두리가 여기를 지난다
     */
    public void setSeatAnchors(float farY, float sideY, float sideX) {
        if (Math.abs(farY - seatFarY) + Math.abs(sideY - seatSideY) + Math.abs(sideX - seatSideX) < 1f) return;
        seatFarY = farY;
        seatSideY = sideY;
        seatSideX = sideX;
        lastW = -1;  // 셰이더도 새 테이블 크기로
        invalidateSelf();
    }

    @Override
    public void draw(Canvas canvas) {
        Rect bounds = getBounds();
        int w = bounds.width();
        int h = bounds.height();
        if (w <= 0 || h <= 0) return;
        canvas.save();
        canvas.translate(bounds.left, bounds.top);

        // 좌석이 있으면 테두리 한가운데(Z_FAR - RIM/2)가 맨 위 좌석 가운데를 지나게 한다
        cx = w * 0.5f;
        float zRim = Z_FAR - RIM * 0.5f;
        float farY = seatFarY > 0f ? seatFarY : FAR_Y * h;
        fy = (NEAR_Y * h - farY) / (1f / Z_NEAR - 1f / zRim);
        yH = NEAR_Y * h - fy / Z_NEAR;
        fx = FAR_HALF * w * Z_FAR;
        if (seatSideY > farY && seatSideX > 0f && seatSideX < cx) {
            // 옆 테두리 한가운데(X = 1 - RIM/2)가 옆 좌석 가운데를 지나게
            float zSide = Math.max(Z_NEAR + RIM, Math.min(zRim, fy / (seatSideY - yH)));
            fx = (cx - seatSideX) * zSide / (1f - RIM * 0.5f);
        }
        float arenaY = arenaCenterY > 0f ? arenaCenterY : h * 0.44f;
        float arenaZ = Math.max(Z_NEAR, Math.min(Z_FAR, fy / (arenaY - yH)));

        roundRect(rimPath, 1f, Z_NEAR, Z_FAR, CORNER);
        roundRect(feltPath, 1f - RIM, Z_NEAR + RIM, Z_FAR - RIM, CORNER - RIM);
        float farEdgeY = py(Z_FAR);

        if (w != lastW || h != lastH || Math.abs(arenaY - lastArenaY) >= 0.5f) {
            roomShader = new LinearGradient(0, 0, 0, h, 0xFF0C1218, 0xFF05080B, Shader.TileMode.CLAMP);
            lampShader = new RadialGradient(cx, arenaY, Math.max(w * 0.55f, h * 0.9f),
                    new int[]{0x22FFE9C4, 0x0AFFE9C4, 0x00000000}, new float[]{0f, 0.45f, 1f},
                    Shader.TileMode.CLAMP);
            woodShader = new LinearGradient(0, farEdgeY, 0, h,
                    new int[]{0xFF7A5536, 0xFF5E3F27, 0xFF432C1B}, new float[]{0f, 0.4f, 1f},
                    Shader.TileMode.CLAMP);
            feltShader = new RadialGradient(cx, arenaY, Math.max(w * 0.5f, h * 0.75f),
                    FELT, FELT_STOPS, Shader.TileMode.CLAMP);
            noiseShader = new BitmapShader(noise, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT);
            shadeShader = new LinearGradient(0, h * 0.72f, 0, h, 0x00000000, 0x99030608,
                    Shader.TileMode.CLAMP);
            lastW = w;
            lastH = h;
            lastArenaY = arenaY;
        }

        // 1. 방 (어두운 바닥 + 테이블 위 조명이 번진 자리)
        paint.setStyle(Paint.Style.FILL);
        paint.setShader(roomShader);
        canvas.drawRect(0, 0, w, h, paint);
        paint.setShader(lampShader);
        canvas.drawRect(0, 0, w, h, paint);
        paint.setShader(null);

        // 2. 테이블이 바닥에 드리운 그림자 (몇 겹으로 번지게)
        for (int i = 3; i >= 1; i--) {
            roundRect(tmp, 1f + 0.02f * i, Z_NEAR, Z_FAR + 0.03f * i, CORNER + 0.02f * i);
            paint.setColor(0x26000000);
            canvas.drawPath(tmp, paint);
        }

        // 3. 나무 테두리 + 결 (테두리와 나란히 도는 가는 선)
        paint.setShader(woodShader);
        canvas.drawPath(rimPath, paint);
        paint.setShader(null);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(1f, 0.8f * density));
        float[] grain = {0.016f, 0.030f, 0.041f, 0.058f, 0.072f, 0.086f, 0.101f, 0.114f};
        for (int i = 0; i < grain.length; i++) {
            float d = grain[i];
            roundRect(tmp, 1f - d, Z_NEAR + d, Z_FAR - d, CORNER - d);
            paint.setColor(i % 2 == 0 ? 0x26000000 : 0x18FFD9B0);
            canvas.drawPath(tmp, paint);
        }
        // 테두리 윗면 하이라이트 (위 조명이 비친 바깥 모서리)
        roundRect(tmp, 1f - 0.006f, Z_NEAR + 0.006f, Z_FAR - 0.006f, CORNER - 0.006f);
        paint.setStrokeWidth(Math.max(1f, 1.2f * density));
        paint.setColor(0x60FFDDB5);
        canvas.drawPath(tmp, paint);
        paint.setStrokeWidth(2f * density);
        paint.setColor(0xFF120B07);
        canvas.drawPath(rimPath, paint);

        // 테두리 안쪽 턱: 펠트로 떨어지는 경사면을 어두운 띠로
        roundRect(tmp, 1f - RIM + 0.018f, Z_NEAR + RIM - 0.018f, Z_FAR - RIM + 0.018f, CORNER - RIM + 0.018f);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xFF2A1A10);
        canvas.drawPath(tmp, paint);

        // 4. 펠트 (조명 + 천 결)
        paint.setStyle(Paint.Style.FILL);
        paint.setShader(feltShader);
        canvas.drawPath(feltPath, paint);
        noiseMatrix.reset();
        if (tableYawDeg != 0f) {
            noiseMatrix.setRotate(-tableYawDeg, cx, arenaY);
        }
        noiseShader.setLocalMatrix(noiseMatrix);
        paint.setShader(noiseShader);
        canvas.drawPath(feltPath, paint);
        paint.setShader(null);

        canvas.save();
        canvas.clipPath(feltPath);
        // 5. 테두리가 펠트에 드리운 안쪽 그림자 (먼 쪽은 짙게, 가까운 쪽은 옅게)
        paint.setStyle(Paint.Style.STROKE);
        for (int i = 0; i < 4; i++) {
            paint.setStrokeWidth((14f - i * 3f) * density);
            paint.setColor(0x1A000000);
            canvas.drawPath(feltPath, paint);
        }
        // 6. 펠트에 인쇄된 선: 안쪽 점선 트랙 + 가운데 원 (바닥에 누운 원이라 납작한 타원으로 보인다)
        float track = 0.11f;
        roundRect(tmp, 1f - RIM - track, Z_NEAR + RIM + track, Z_FAR - RIM - track, CORNER - RIM);
        paint.setStrokeWidth(Math.max(1f, 1.3f * density));
        paint.setColor(0x3826C6DA);
        paint.setPathEffect(dash);
        canvas.drawPath(tmp, paint);
        paint.setPathEffect(null);
        ellipseOnTable(tmp, 0f, arenaZ, 0.40f, 0.30f);
        paint.setStrokeWidth(Math.max(1.2f, 1.6f * density));
        paint.setColor(0x3040E0FF);
        canvas.drawPath(tmp, paint);
        ellipseOnTable(tmp, 0f, arenaZ, 0.44f, 0.335f);
        paint.setStrokeWidth(Math.max(1f, 0.8f * density));
        paint.setColor(0x1A40E0FF);
        canvas.drawPath(tmp, paint);
        canvas.restore();

        // 7. 테두리 안쪽 모서리의 가는 네온 상감 (사이버 느낌만 살짝)
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(1f, 1.1f * density));
        paint.setColor(0x7026C6DA);
        canvas.drawPath(feltPath, paint);

        // 8. 내 손패 자리(가까운 쪽)는 선 없이 그림자로만 눌러 준다
        paint.setStyle(Paint.Style.FILL);
        paint.setShader(shadeShader);
        canvas.drawRect(0, h * 0.72f, w, h, paint);
        paint.setShader(null);
        canvas.restore();

    }

    private float py(float z) {
        return yH + fy / z;
    }

    /** 테이블 로컬 3D 바닥 평면 (x, z)를 현재 yaw 각도로 회전한 뒤 원근 화면 좌표(projX, projY)로 투영한다. */
    private void projectTable(float x, float z) {
        float rx = x;
        float rz = z;
        if (tableYawDeg != 0f) {
            float zMid = (Z_NEAR + Z_FAR) * 0.5f;
            float halfZ = (Z_FAR - Z_NEAR) * 0.5f;
            float u = x;
            float v = (z - zMid) / halfZ;
            float ru = u * yawCos - v * yawSin;
            float rv = u * yawSin + v * yawCos;
            rx = ru;
            rz = Math.max(0.45f, zMid + rv * halfZ);
        }
        projX = cx + fx * rx / rz;
        projY = yH + fy / rz;
    }

    /** 테이블 평면 위 둥근 직사각형(반폭 half, 깊이 zn~zf, 모서리 r)을 투영한 경로. */
    private void roundRect(Path p, float half, float zn, float zf, float r) {
        r = Math.max(0.01f, Math.min(r, Math.min(half, (zf - zn) / 2f)));
        p.reset();
        projectTable(-half + r, zf);
        p.moveTo(projX, projY);
        projectTable(half - r, zf);
        p.lineTo(projX, projY);
        corner(p, half - r, zf - r, r, 90, 0);
        projectTable(half, zn + r);
        p.lineTo(projX, projY);
        corner(p, half - r, zn + r, r, 0, -90);
        projectTable(-half + r, zn);
        p.lineTo(projX, projY);
        corner(p, -half + r, zn + r, r, -90, -180);
        projectTable(-half, zf - r);
        p.lineTo(projX, projY);
        corner(p, -half + r, zf - r, r, 180, 90);
        p.close();
    }

    /** 모서리 호를 잘게 나눠 투영 (직선은 투영해도 직선이라 모서리만 나누면 된다). */
    private void corner(Path p, float ox, float oz, float r, float fromDeg, float toDeg) {
        int steps = 10;
        for (int i = 1; i <= steps; i++) {
            double a = Math.toRadians(fromDeg + (toDeg - fromDeg) * i / steps);
            float x = ox + r * (float) Math.cos(a);
            float z = oz + r * (float) Math.sin(a);
            projectTable(x, z);
            p.lineTo(projX, projY);
        }
    }

    /** 테이블 평면 위 타원(가로 반지름 rx, 깊이 반지름 rz)을 투영한 경로. */
    private void ellipseOnTable(Path p, float ox, float oz, float rx, float rz) {
        p.reset();
        int steps = 48;
        for (int i = 0; i <= steps; i++) {
            double a = 2 * Math.PI * i / steps;
            float lx = rx * (float) Math.cos(a);
            float lz = rz * (float) Math.sin(a);
            float wx = ox + lx;
            float wz = oz + lz;
            if (tableYawDeg != 0f) {
                float u = lx / rx;
                float v = lz / rz;
                wx = ox + (u * yawCos - v * yawSin) * rx;
                wz = oz + (u * yawSin + v * yawCos) * rz;
            }
            wz = Math.max(Z_NEAR + 0.01f, wz);
            float sx = cx + fx * wx / wz;
            float sy = yH + fy / wz;
            if (i == 0) p.moveTo(sx, sy);
            else p.lineTo(sx, sy);
        }
        p.close();
    }

    /** 펠트 천 결: 아주 옅은 밝고 어두운 점을 흩뿌린 작은 타일. */
    private static Bitmap makeNoise(int size) {
        Bitmap b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Random r = new Random(7);
        int[] px = new int[size * size];
        for (int i = 0; i < px.length; i++) {
            int v = r.nextInt(100);
            if (v < 18) px[i] = 0x0E000000;
            else if (v < 30) px[i] = 0x0AFFFFFF;
            else px[i] = 0;
        }
        b.setPixels(px, 0, size, 0, 0, size, size);
        return b;
    }

    @Override
    public void setAlpha(int alpha) {
        paint.setAlpha(alpha);
    }

    @Override
    public void setColorFilter(ColorFilter colorFilter) {
        paint.setColorFilter(colorFilter);
    }

    @Override
    public int getOpacity() {
        return PixelFormat.OPAQUE;
    }
}
