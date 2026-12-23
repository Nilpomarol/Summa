package com.gestorfinances.app.data.repository

import java.util.UUID

/** The categories a new database starts with, in their order; each app names them in its language. */
enum class DefaultCategory(val kind: CategoryKind, val nature: CategoryNature, val icon: String, val color: String) {
    HOUSING(CategoryKind.EXPENSE, CategoryNature.FIXED, "home", "#C98553"),
    GROCERIES(CategoryKind.EXPENSE, CategoryNature.VARIABLE, "shopping_cart", "#66854B"),
    RESTAURANTS(CategoryKind.EXPENSE, CategoryNature.VARIABLE, "restaurant", "#B5614A"),
    TRANSPORT(CategoryKind.EXPENSE, CategoryNature.VARIABLE, "directions_car", "#4E6FA3"),
    LEISURE(CategoryKind.EXPENSE, CategoryNature.VARIABLE, "sports_esports", "#8574B3"),
    SUBSCRIPTIONS(CategoryKind.EXPENSE, CategoryNature.FIXED, "credit_card", "#3E8588"),
    SALARY(CategoryKind.INCOME, CategoryNature.FIXED, "payments", "#66854B"),
    OTHER_INCOME(CategoryKind.INCOME, CategoryNature.VARIABLE, "savings", "#4E6FA3"),
    ;

    fun draft(name: String) = CategoryDraft(
        id = UUID.randomUUID().toString(),
        name = name,
        kind = kind,
        nature = nature,
        parentId = null,
        icon = icon,
        color = color,
        displayOrder = ordinal.toLong(),
    )
}
