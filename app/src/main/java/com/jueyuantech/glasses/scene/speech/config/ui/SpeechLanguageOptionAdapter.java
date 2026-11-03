package com.jueyuantech.glasses.scene.speech.config.ui;

import android.content.Context;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.jueyuantech.glasses.R;

import java.util.ArrayList;
import java.util.List;

public class SpeechLanguageOptionAdapter extends BaseAdapter {

    public static class DisplayItem {
        public String langId;
        public String titleCn;
        public String displayName;
        public boolean isSelected;

        public DisplayItem(String langId, String titleCn, String displayName, boolean isSelected) {
            this.langId = langId;
            this.titleCn = titleCn;
            this.displayName = displayName;
            this.isSelected = isSelected;
        }
    }

    private final Context context;
    private final List<DisplayItem> items;

    public SpeechLanguageOptionAdapter(Context context, List<DisplayItem> items) {
        this.context = context;
        this.items = items == null ? new ArrayList<>() : items;
    }

    @Override
    public int getCount() {
        return items.size();
    }

    @Override
    public DisplayItem getItem(int position) {
        return items.get(position);
    }

    @Override
    public long getItemId(int position) {
        return position;
    }

    @Override
    public View getView(int position, View convertView, ViewGroup parent) {
        ViewHolder holder;
        if (convertView == null) {
            convertView = LayoutInflater.from(context).inflate(R.layout.item_language_config, parent, false);
            holder = new ViewHolder();
            holder.titleCnTv = convertView.findViewById(R.id.tv_title_cn);
            holder.originalTv = convertView.findViewById(R.id.tv_title_original);
            holder.textContainer = convertView.findViewById(R.id.ll_text_container);
            convertView.setTag(holder);
        } else {
            holder = (ViewHolder) convertView.getTag();
        }

        DisplayItem item = getItem(position);
        holder.titleCnTv.setText(item.titleCn);

        if (TextUtils.isEmpty(item.displayName)) {
            holder.originalTv.setVisibility(View.GONE);
        } else {
            holder.originalTv.setVisibility(View.VISIBLE);
            holder.originalTv.setText(item.displayName);
        }

        holder.textContainer.setBackgroundResource(item.isSelected
                ? R.drawable.bg_speech_language_option_selected
                : R.drawable.bg_speech_language_option_normal);

        return convertView;
    }

    public void setSelectedLangId(String langId) {
        for (DisplayItem item : items) {
            item.isSelected = item.langId != null && item.langId.equals(langId);
        }
        notifyDataSetChanged();
    }

    public String getSelectedLangId() {
        for (DisplayItem item : items) {
            if (item.isSelected) {
                return item.langId;
            }
        }
        return null;
    }

    private static class ViewHolder {
        TextView titleCnTv;
        TextView originalTv;
        LinearLayout textContainer;
    }
}
