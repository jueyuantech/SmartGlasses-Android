package com.jytekai.floatair.device.api;

public final class FloatairApp {
    private final int id;
    private final String name;

    public FloatairApp(int id, String name) {
        this.id = id;
        this.name = name;
    }

    public int getId() {
        return id;
    }

    public String getName() {
        return name;
    }
}
