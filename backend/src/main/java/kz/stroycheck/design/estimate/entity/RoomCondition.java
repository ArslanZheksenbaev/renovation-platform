package kz.stroycheck.design.estimate.entity;

/** State of the room before the finishing; decides the preparation works (TZ-10, p. 4.6). */
public enum RoomCondition {
    READY,
    NEW_BUILDING,
    SECONDARY
}
