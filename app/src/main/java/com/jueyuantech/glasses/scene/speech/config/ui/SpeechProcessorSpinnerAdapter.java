package com.jueyuantech.glasses.scene.speech.config.ui;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.TextView;

import com.jueyuantech.glasses.scene.speech.config.catalog.ProcessorCapability;
import com.jueyuantech.glasses.scene.speech.config.catalog.ProcessorUiNameMapper;

import java.util.ArrayList;
import java.util.List;

public class SpeechProcessorSpinnerAdapter extends BaseAdapter {

    private final Context context;
    private final List<ProcessorCapability> items;

    public SpeechProcessorSpinnerAdapter(Context context, List<ProcessorCapability> items) {
        this.context = context;
        this.items = items == null ? new ArrayList<>() : items;
    }

    @Override
    public int getCount() {
        return items.size();
    }

    @Override
    public ProcessorCapability getItem(int position) {
        return items.get(position);
    }

    @Override
    public long getItemId(int position) {
        return position;
    }

    @Override
    public View getView(int position, View convertView, ViewGroup parent) {
        TextView view;
        if (convertView == null) {
            view = (TextView) LayoutInflater.from(context).inflate(
                    android.R.layout.simple_spinner_item, parent, false);
        } else {
            view = (TextView) convertView;
        }

        ProcessorCapability item = getItem(position);
        String processorId = item.getId();
        String uiName = ProcessorUiNameMapper.getUiName(processorId);
        view.setText(uiName != null ? uiName : processorId);

        return view;
    }

    @Override
    public View getDropDownView(int position, View convertView, ViewGroup parent) {
        TextView view;
        if (convertView == null) {
            view = (TextView) LayoutInflater.from(context).inflate(
                    android.R.layout.simple_spinner_dropdown_item, parent, false);
        } else {
            view = (TextView) convertView;
        }

        ProcessorCapability item = getItem(position);
        String processorId = item.getId();
        String uiName = ProcessorUiNameMapper.getUiName(processorId);
        view.setText(uiName != null ? uiName : processorId);

        return view;
    }

    public int getPositionByProcessorId(String processorId) {
        for (int i = 0; i < items.size(); i++) {
            if (items.get(i).getId().equals(processorId)) {
                return i;
            }
        }
        return -1;
    }
}
