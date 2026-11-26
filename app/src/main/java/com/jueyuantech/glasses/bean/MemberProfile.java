package com.jueyuantech.glasses.bean;

import android.os.Parcel;
import android.os.Parcelable;

/**
 * C端会员资料（member 体系）。
 *
 * <p>与后台 {@code /api/v2/member/profile} 返回结构对齐：{@code dialCode} 为国际电话区号（纯数字，如 86），
 * {@code number} 为不含区号的本地号码。member 体系不再使用旧若依体系的 {@code userInfo}，
 * 会员身份统一以 {@code memberId} 为准。</p>
 */
public class MemberProfile implements Parcelable {
    private long memberId;
    private String memberNo;
    private String nickname;
    private String avatar;
    private String email;
    private String dialCode;
    private String number;
    private boolean numberBound;

    public static final Creator<MemberProfile> CREATOR = new Creator<MemberProfile>() {
        @Override
        public MemberProfile createFromParcel(Parcel in) {
            return new MemberProfile(in);
        }

        @Override
        public MemberProfile[] newArray(int size) {
            return new MemberProfile[size];
        }
    };

    public MemberProfile() {
    }

    protected MemberProfile(Parcel in) {
        memberId = in.readLong();
        memberNo = in.readString();
        nickname = in.readString();
        avatar = in.readString();
        email = in.readString();
        dialCode = in.readString();
        number = in.readString();
        numberBound = in.readByte() != 0;
    }

    public long getMemberId() {
        return memberId;
    }

    public void setMemberId(long memberId) {
        this.memberId = memberId;
    }

    public String getMemberNo() {
        return memberNo;
    }

    public void setMemberNo(String memberNo) {
        this.memberNo = memberNo;
    }

    public String getNickname() {
        return nickname;
    }

    public void setNickname(String nickname) {
        this.nickname = nickname;
    }

    public String getAvatar() {
        return avatar;
    }

    public void setAvatar(String avatar) {
        this.avatar = avatar;
    }

    public String getEmail() {
        return email;
    }

    public void setEmail(String email) {
        this.email = email;
    }

    public String getDialCode() {
        return dialCode;
    }

    public void setDialCode(String dialCode) {
        this.dialCode = dialCode;
    }

    public String getNumber() {
        return number;
    }

    public void setNumber(String number) {
        this.number = number;
    }

    public boolean isNumberBound() {
        return numberBound;
    }

    public void setNumberBound(boolean numberBound) {
        this.numberBound = numberBound;
    }

    /** 展示用完整号码：{@code +区号 本地号码}，未绑定号码时返回空串。 */
    public String getDisplayNumber() {
        if (!numberBound || number == null || number.isEmpty()) {
            return "";
        }
        if (dialCode == null || dialCode.isEmpty()) {
            return number;
        }
        return "+" + dialCode + " " + number;
    }

    @Override
    public int describeContents() {
        return 0;
    }

    @Override
    public void writeToParcel(Parcel dest, int flags) {
        dest.writeLong(memberId);
        dest.writeString(memberNo);
        dest.writeString(nickname);
        dest.writeString(avatar);
        dest.writeString(email);
        dest.writeString(dialCode);
        dest.writeString(number);
        dest.writeByte((byte) (numberBound ? 1 : 0));
    }
}
