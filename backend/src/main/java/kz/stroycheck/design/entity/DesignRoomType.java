package kz.stroycheck.design.entity;

import lombok.Getter;

@Getter
public enum DesignRoomType {
    LIVING("living room"),
    BEDROOM("bedroom"),
    KITCHEN("kitchen"),
    BATHROOM("bathroom"),
    HALLWAY("hallway"),
    KIDS("children's room");

    /** How the room is named in the image prompt. */
    private final String promptName;

    DesignRoomType(String promptName) {
        this.promptName = promptName;
    }
}
