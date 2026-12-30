package dev.bastion.app.ui.design

import androidx.annotation.StringRes
import dev.bastion.app.domain.design.FurnitureKind
import dev.bastion.app.domain.design.ItemGroup
import dev.bastion.app.domain.design.ItemKind
import dev.bastion.app.domain.design.ItemStatus
import dev.bastion.app.domain.design.Problem
import dev.bastion.app.domain.design.Wall
import dev.bastion.feature.design.R

@StringRes
internal fun kindName(kind: FurnitureKind): Int = when (kind) {
    FurnitureKind.SOFA -> R.string.design_kind_sofa
    FurnitureKind.BED -> R.string.design_kind_bed
    FurnitureKind.TABLE -> R.string.design_kind_table
    FurnitureKind.CHAIR -> R.string.design_kind_chair
    FurnitureKind.WARDROBE -> R.string.design_kind_wardrobe
    FurnitureKind.COUNTER -> R.string.design_kind_counter
    FurnitureKind.FRIDGE -> R.string.design_kind_fridge
    FurnitureKind.OVEN -> R.string.design_kind_oven
    FurnitureKind.SINK -> R.string.design_kind_sink
    FurnitureKind.WASHER -> R.string.design_kind_washer
    FurnitureKind.TOILET -> R.string.design_kind_toilet
    FurnitureKind.BATHTUB -> R.string.design_kind_bathtub
    FurnitureKind.SHOWER -> R.string.design_kind_shower
    FurnitureKind.TV_UNIT -> R.string.design_kind_tv_unit
    FurnitureKind.DESK -> R.string.design_kind_desk
    FurnitureKind.SHELF -> R.string.design_kind_shelf
    FurnitureKind.RUG -> R.string.design_kind_rug
    FurnitureKind.PLANT -> R.string.design_kind_plant
    FurnitureKind.BOX -> R.string.design_kind_box
}

@StringRes
internal fun itemName(kind: ItemKind): Int = when (kind) {
    ItemKind.WATER_HEATER -> R.string.design_item_water_heater
    ItemKind.CENTRAL_HEATING -> R.string.design_item_central_heating
    ItemKind.WINDOW -> R.string.design_item_window
    ItemKind.PAINT -> R.string.design_item_paint
    ItemKind.ELECTRICS -> R.string.design_item_electrics
    ItemKind.PLUMBING -> R.string.design_item_plumbing
    ItemKind.OTHER -> R.string.design_item_other
    ItemKind.ATTIC -> R.string.design_item_attic
    ItemKind.GARAGE -> R.string.design_item_garage
    ItemKind.PARKING -> R.string.design_item_parking
    ItemKind.INSULATION -> R.string.design_item_insulation
    ItemKind.ROOF -> R.string.design_item_roof
    ItemKind.LIFT -> R.string.design_item_lift
    ItemKind.FACADE -> R.string.design_item_facade
}

@StringRes
internal fun groupName(group: ItemGroup): Int = when (group) {
    ItemGroup.EQUIPMENT -> R.string.design_group_house
    ItemGroup.FEATURE -> R.string.design_group_features
    ItemGroup.WORK -> R.string.design_group_works
}

@StringRes
internal fun statusName(status: ItemStatus): Int = when (status) {
    ItemStatus.NOT_SET -> R.string.design_status_none
    ItemStatus.DONE -> R.string.design_status_done
    ItemStatus.PLANNED -> R.string.design_status_planned
}

@StringRes
internal fun wallName(wall: Wall): Int = when (wall) {
    Wall.NORTH -> R.string.design_wall_north
    Wall.EAST -> R.string.design_wall_east
    Wall.SOUTH -> R.string.design_wall_south
    Wall.WEST -> R.string.design_wall_west
}

@StringRes
internal fun problemText(problem: Problem): Int = when (problem) {
    Problem.NAME_MISSING -> R.string.design_error_name
    Problem.NAME_LONG, Problem.DETAIL_LONG -> R.string.design_error_long
    Problem.OUTSIDE -> R.string.design_error_outside
    Problem.YEAR -> R.string.design_error_year
    Problem.STYLE, Problem.PIECE -> R.string.design_error_rejected
    Problem.PHOTO_TYPE -> R.string.design_bad_file
    Problem.PHOTOS_FIRST -> R.string.design_error_photos_first
    Problem.TOO_LARGE -> R.string.design_too_large
}

/** The colours offered for walls, floors and furniture, with their names. */
internal val SWATCHES: List<Pair<String, Int>> = listOf(
    "#FAFAFA" to R.string.design_color_white,
    "#FAF3E0" to R.string.design_color_cream,
    "#D7CCC8" to R.string.design_color_beige,
    "#C8A27A" to R.string.design_color_light_wood,
    "#6D4C41" to R.string.design_color_dark_wood,
    "#CFD8DC" to R.string.design_color_silver,
    "#546E7A" to R.string.design_color_dark_grey,
    "#212121" to R.string.design_color_black,
    "#C62828" to R.string.design_color_red,
    "#BF6B4A" to R.string.design_color_terracotta,
    "#F9C74F" to R.string.design_color_yellow,
    "#8AAE7A" to R.string.design_color_sage,
    "#2E7D32" to R.string.design_color_green,
    "#90CAF9" to R.string.design_color_light_blue,
    "#283593" to R.string.design_color_navy,
    "#F48FB1" to R.string.design_color_pink,
)
