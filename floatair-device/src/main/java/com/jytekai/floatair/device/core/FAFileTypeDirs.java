package com.jytekai.floatair.device.core;

import com.jueyuantech.venussdk.VNConstant;

final class FAFileTypeDirs {
    private FAFileTypeDirs() {
    }

    static String getDirByType(int type) {
        switch (type) {
            case VNConstant.VNFile.Type.PROMPTER:
                return "/data/prompter";
            case VNConstant.VNFile.Type.GALLERY:
                return "/data/gallery";
            case VNConstant.VNFile.Type.READER:
                return "/data/reader";
            case VNConstant.VNFile.Type.I18N:
                return "/data/i18n";
            case VNConstant.VNFile.Type.FONT:
                return "/data/font";
            default:
                throw new IllegalArgumentException("Invalid file type: " + type);
        }
    }
}
