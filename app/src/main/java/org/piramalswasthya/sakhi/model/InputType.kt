package org.piramalswasthya.sakhi.model

//-----------------Do NOT mess with order of enum values ----------------------//
enum class InputType {
    EDIT_TEXT,
    DROPDOWN,
    RADIO,
    DATE_PICKER,
    TEXT_VIEW,
    IMAGE_VIEW,
    CHECKBOXES,
    TIME_PICKER,
    HEADLINE,
    AGE_PICKER,
    FILE_UPLOAD,
    MULTIFILE_UPLOAD,
    BUTTON,
    NUMBER_PICKER,
    TEXT_VIEW_PAIR,
    SWITCH // FLW-1250: Yes/No toggle; entries = [No, Yes]
}