package com.jithintm.sift.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.CompareArrows
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.jithintm.sift.core.Categories


private val icons = mapOf(
    "Food" to Icons.Default.Restaurant, "Groceries" to Icons.Default.ShoppingBasket,
    "Transport" to Icons.Default.DirectionsCar, "Shopping" to Icons.Default.ShoppingBag,
    "Bills" to Icons.Default.Bolt, "Rent" to Icons.Default.Home,
    "Entertainment" to Icons.Default.Movie, "Health" to Icons.Default.Favorite,
    "Travel" to Icons.Default.Flight, "Education" to Icons.Default.School,
    "EMI & loans" to Icons.Default.AccountBalance, Categories.INVEST to Icons.Default.Savings,
    "Cash" to Icons.Default.Payments, "Charges" to Icons.Default.Receipt,
    "Salary" to Icons.Default.Work, "Interest" to Icons.Default.Percent,
    Categories.TRANSFERS to Icons.AutoMirrored.Filled.CompareArrows,
    Categories.SELF to Icons.AutoMirrored.Filled.CompareArrows,
    Categories.REPAID to Icons.Default.Handshake,
    Categories.LENT to Icons.Default.VolunteerActivism,
)

/** The category's picture in an ink circle. */
fun categoryIcon(name: String) = icons[name] ?: Icons.Default.Category

/** Only for real categories, so that other choices are not given a wrong picture. */
fun knownIcon(name: String) = icons[name]

@Composable
fun CategoryBadge(name: String) {
    Box(Modifier.size(46.dp).background(if (MaterialTheme.colorScheme.background.red < 0.5f) Color(0xFF2C3431) else Ink, CircleShape), Alignment.Center) {
        Icon(icons[name] ?: Icons.Default.Category, name, Modifier.size(22.dp), tint = heroColor)
    }
}
