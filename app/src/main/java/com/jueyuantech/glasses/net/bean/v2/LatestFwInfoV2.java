package com.jueyuantech.glasses.net.bean.v2;

import com.google.gson.annotations.SerializedName;

import java.io.Serializable;

public class LatestFwInfoV2 implements Serializable {

    private static final long serialVersionUID = 1L;

    @SerializedName("id")
    private String id;
    @SerializedName("verCode")
    private String verCode;
    @SerializedName("verName")
    private String verName;
    @SerializedName("verDesc")
    private String verDesc;
    @SerializedName("byCasePackage")
    private PackageDTO byCasePackage;
    @SerializedName("directPackage")
    private PackageDTO directPackage;

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public String getVerCode() {
        return verCode;
    }

    public void setVerCode(String verCode) {
        this.verCode = verCode;
    }

    public String getVerName() {
        return verName;
    }

    public void setVerName(String verName) {
        this.verName = verName;
    }

    public String getVerDesc() {
        return verDesc;
    }

    public void setVerDesc(String verDesc) {
        this.verDesc = verDesc;
    }

    public PackageDTO getByCasePackage() {
        return byCasePackage;
    }

    public void setByCasePackage(PackageDTO byCasePackage) {
        this.byCasePackage = byCasePackage;
    }

    public PackageDTO getDirectPackage() {
        return directPackage;
    }

    public void setDirectPackage(PackageDTO directPackage) {
        this.directPackage = directPackage;
    }

    public boolean hasAvailablePackage() {
        return byCasePackage != null || directPackage != null;
    }

    public static class PackageDTO implements Serializable {

        private static final long serialVersionUID = 1L;

        @SerializedName("type")
        private Integer type;
        @SerializedName("size")
        private String size;
        @SerializedName("checksum")
        private String checksum;
        @SerializedName("seq")
        private Integer seq;
        @SerializedName("isEnabled")
        private Integer isEnabled;
        @SerializedName("min")
        private String min;

        public Integer getType() {
            return type;
        }

        public void setType(Integer type) {
            this.type = type;
        }

        public String getSize() {
            return size;
        }

        public void setSize(String size) {
            this.size = size;
        }

        public String getChecksum() {
            return checksum;
        }

        public void setChecksum(String checksum) {
            this.checksum = checksum;
        }

        public Integer getSeq() {
            return seq;
        }

        public void setSeq(Integer seq) {
            this.seq = seq;
        }

        public Integer getIsEnabled() {
            return isEnabled;
        }

        public void setIsEnabled(Integer isEnabled) {
            this.isEnabled = isEnabled;
        }

        public String getMin() {
            return min;
        }

        public void setMin(String min) {
            this.min = min;
        }
    }
}
