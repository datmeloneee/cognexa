package com.cognexa.dataaccess.entity;

public enum CommunityRole {
    OWNER,
    ADMIN,
    MODERATOR,
    MEMBER;

    /** Может удалять чужие сообщения. */
    public boolean canModerate() {
        return this != MEMBER;
    }
}
