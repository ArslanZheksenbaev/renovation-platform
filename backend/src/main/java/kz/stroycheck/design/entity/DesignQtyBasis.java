package kz.stroycheck.design.entity;

/** The base the amount of a catalog material is counted from (TZ-10, p. 4.2). */
public enum DesignQtyBasis {
    FLOOR_AREA,
    CEILING_AREA,
    WALL_AREA,
    BASEBOARD_LENGTH,
    PERIMETER,
    ROOM
}
