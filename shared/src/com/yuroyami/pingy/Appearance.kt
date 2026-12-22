package com.yuroyami.pingy

/** The two artistic renderings of a ping graph. One dataset, two geometries. */
enum class GraphStyle {
    /** Discrete color-coded bars; each ping is its own rectangle. */
    PINGLETTES,

    /** One continuous ridge: diagonal slopes between ping points, color blending along the range. */
    MOUNTAIN_SLOPES,
}

/** How the cockpit arranges its panels. */
enum class PanelLayout {
    /** Classic single-column stack. */
    COLUMN,

    /** Two panels per row, laid out like frames on a film strip. */
    GRID,

    /** One panel per page, swiped horizontally. */
    PAGER,
}
