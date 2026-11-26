package com.jueyuantech.glasses.net.bean;

import java.util.List;

public class CountryResult {

    private String msg;
    private int code;
    private List<CountryBean> data;

    public String getMsg() {
        return msg;
    }

    public void setMsg(String msg) {
        this.msg = msg;
    }

    public int getCode() {
        return code;
    }

    public void setCode(int code) {
        this.code = code;
    }

    public List<CountryBean> getData() {
        return data;
    }

    public void setData(List<CountryBean> data) {
        this.data = data;
    }

    public static class CountryBean {
        private String dialCode;
        private String dialPrefix;
        private String countryNameZh;
        private String countryNameEn;
        private int sort;

        public String getDialCode() {
            return dialCode;
        }

        public void setDialCode(String dialCode) {
            this.dialCode = dialCode;
        }

        public String getDialPrefix() {
            return dialPrefix;
        }

        public void setDialPrefix(String dialPrefix) {
            this.dialPrefix = dialPrefix;
        }

        public String getCountryNameZh() {
            return countryNameZh;
        }

        public void setCountryNameZh(String countryNameZh) {
            this.countryNameZh = countryNameZh;
        }

        public String getCountryNameEn() {
            return countryNameEn;
        }

        public void setCountryNameEn(String countryNameEn) {
            this.countryNameEn = countryNameEn;
        }

        public int getSort() {
            return sort;
        }

        public void setSort(int sort) {
            this.sort = sort;
        }
    }
}
