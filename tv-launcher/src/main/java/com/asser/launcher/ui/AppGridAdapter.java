package com.asser.launcher.ui;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.asser.launcher.R;
import com.asser.launcher.util.AppInfo;
import com.asser.launcher.util.IconCache;

import java.util.ArrayList;
import java.util.List;

/**
 * Fast virtualized GridView adapter using ViewHolder recycling and zero-reflow focus borders.
 */
public final class AppGridAdapter extends BaseAdapter {
    private final Context ctx;
    private final IconCache iconCache;
    private final List<AppInfo> items = new ArrayList<AppInfo>();
    private boolean darkTheme = true;

    private final int iconPx;
    private final int padPx;
    private final int badgePadH;
    private final int cardHeightPx;

    public AppGridAdapter(Context ctx, IconCache iconCache) {
        this.ctx = ctx;
        this.iconCache = iconCache;
        float d = ctx.getResources().getDisplayMetrics().density;
        this.iconPx = Math.round(48f * d);
        this.padPx = Math.round(10f * d);
        this.badgePadH = Math.round(6f * d);
        this.cardHeightPx = Math.round(112f * d);
    }

    public void setDarkTheme(boolean dark) {
        this.darkTheme = dark;
        notifyDataSetChanged();
    }

    public void setItems(List<AppInfo> newItems) {
        items.clear();
        if (newItems != null) {
            items.addAll(newItems);
        }
        notifyDataSetChanged();
    }

    @Override
    public int getCount() {
        return items.size();
    }

    @Override
    public AppInfo getItem(int position) {
        return items.get(position);
    }

    @Override
    public long getItemId(int position) {
        return position;
    }

    @Override
    public View getView(int position, View convertView, ViewGroup parent) {
        ViewHolder h;
        if (convertView == null) {
            LinearLayout card = new LinearLayout(ctx);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setGravity(Gravity.CENTER);
            card.setPadding(padPx, padPx, padPx, padPx);
            card.setMinimumHeight(cardHeightPx);

            TextView badge = new TextView(ctx);
            badge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f);
            badge.setTypeface(Typeface.DEFAULT_BOLD);
            badge.setPadding(badgePadH, 1, badgePadH, 1);
            badge.setIncludeFontPadding(false);

            ImageView icon = new ImageView(ctx);
            icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
            LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(iconPx, iconPx);
            card.addView(icon, ilp);

            TextView label = new TextView(ctx);
            label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
            label.setGravity(Gravity.CENTER);
            label.setSingleLine(true);
            label.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
            );
            llp.topMargin = badgePadH;
            card.addView(label, llp);

            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
            );
            blp.topMargin = 2;
            card.addView(badge, blp);

            h = new ViewHolder();
            h.card = card;
            h.icon = icon;
            h.label = label;
            h.badge = badge;
            card.setTag(h);
            convertView = card;
        } else {
            h = (ViewHolder) convertView.getTag();
        }

        AppInfo info = items.get(position);
        // Theme-safe styling applied on every bind (never relies on stale cached text color)
        h.card.setBackgroundResource(darkTheme ? R.drawable.tv_card_dark : R.drawable.tv_card_light);
        h.label.setTextColor(darkTheme ? Color.parseColor("#E6EDF3") : Color.parseColor("#0F172A"));
        h.label.setText(info.label);

        if (info.pinned) {
            h.badge.setText("★ مفضلة");
            h.badge.setTextColor(darkTheme ? Color.parseColor("#38BDF8") : Color.parseColor("#0284C7"));
            h.badge.setVisibility(View.VISIBLE);
        } else {
            // INVISIBLE keeps card height strictly constant (zero reflow)
            h.badge.setText(" ");
            h.badge.setVisibility(View.INVISIBLE);
        }

        iconCache.loadInto(info.packageName, h.icon);
        return convertView;
    }

    private static final class ViewHolder {
        LinearLayout card;
        ImageView icon;
        TextView label;
        TextView badge;
    }
}
