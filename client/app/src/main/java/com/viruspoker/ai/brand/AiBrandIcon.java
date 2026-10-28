package com.viruspoker.ai.brand;

import android.content.Context;
import android.graphics.drawable.Drawable;
import android.widget.ImageView;
import android.widget.TextView;
import androidx.appcompat.content.res.AppCompatResources;

/** 작은 좌석에서도 로고 비율과 여백을 유지하는 공통 표시 도우미. */
public final class AiBrandIcon {
    private AiBrandIcon() { }

    public static ImageView view(Context context, String key) {
        ImageView view = new ImageView(context);
        bind(view, key);
        view.setScaleType(ImageView.ScaleType.FIT_CENTER);
        int inset = Math.round(3 * context.getResources().getDisplayMetrics().density);
        view.setPadding(inset, inset, inset, inset);
        return view;
    }

    public static void bind(ImageView view, String key) {
        AiBrand brand = AiBrand.fromKey(key);
        view.setImageResource(brand.drawable);
        view.setContentDescription(brand.label);
    }

    public static void leading(TextView view, String key, int sizeDp) {
        AiBrand brand = AiBrand.fromKey(key);
        Drawable icon = AppCompatResources.getDrawable(view.getContext(), brand.drawable);
        if (icon != null) {
            int size = Math.round(sizeDp * view.getResources().getDisplayMetrics().density);
            icon.setBounds(0, 0, size, size);
            view.setCompoundDrawablesRelative(icon, null, null, null);
            view.setCompoundDrawablePadding(Math.round(5 * view.getResources().getDisplayMetrics().density));
        }
    }
}
