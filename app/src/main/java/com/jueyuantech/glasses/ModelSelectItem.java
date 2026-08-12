package com.jueyuantech.glasses;

public class ModelSelectItem {
    private String text;
    private int value;
    private int imageResId;

    public ModelSelectItem(String text, int value) {
        this.text = text;
        this.value = value;
    }

    public ModelSelectItem(String text, int value, int imageResId) {
        this.text = text;
        this.value = value;
        this.imageResId = imageResId;
    }

    public String getText() {
        return text;
    }

    public int getValue() {
        return value;
    }

    public int getImageResId() {
        return imageResId;
    }
}