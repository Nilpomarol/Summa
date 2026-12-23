package com.gestorfinances.app.ui.onboarding

import androidx.compose.runtime.Composable
import com.gestorfinances.app.data.repository.DefaultCategory
import com.gestorfinances.ui.resources.Res
import com.gestorfinances.ui.resources.category_seed_groceries
import com.gestorfinances.ui.resources.category_seed_housing
import com.gestorfinances.ui.resources.category_seed_leisure
import com.gestorfinances.ui.resources.category_seed_other_income
import com.gestorfinances.ui.resources.category_seed_restaurants
import com.gestorfinances.ui.resources.category_seed_salary
import com.gestorfinances.ui.resources.category_seed_subscriptions
import com.gestorfinances.ui.resources.category_seed_transport
import org.jetbrains.compose.resources.stringResource

/** The categories a new database starts with, named in the app's language. */
@Composable
fun defaultCategorySeeds(): List<DefaultCategorySeed> =
    DefaultCategory.entries.map { category ->
        val name = when (category) {
            DefaultCategory.HOUSING -> Res.string.category_seed_housing
            DefaultCategory.GROCERIES -> Res.string.category_seed_groceries
            DefaultCategory.RESTAURANTS -> Res.string.category_seed_restaurants
            DefaultCategory.TRANSPORT -> Res.string.category_seed_transport
            DefaultCategory.LEISURE -> Res.string.category_seed_leisure
            DefaultCategory.SUBSCRIPTIONS -> Res.string.category_seed_subscriptions
            DefaultCategory.SALARY -> Res.string.category_seed_salary
            DefaultCategory.OTHER_INCOME -> Res.string.category_seed_other_income
        }
        DefaultCategorySeed(stringResource(name), category.kind, category.nature, category.icon, category.color, category.ordinal.toLong())
    }
