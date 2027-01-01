package com.jithintm.sift.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.CompareArrows
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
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

/** The pictures that can be picked for a category. The keys are saved, so they stay as they are. */
val pictures = linkedMapOf(
    "food" to Icons.Default.Restaurant, "cafe" to Icons.Default.LocalCafe, "drinks" to Icons.Default.LocalBar,
    "basket" to Icons.Default.ShoppingBasket, "bag" to Icons.Default.ShoppingBag, "clothes" to Icons.Default.Checkroom,
    "car" to Icons.Default.DirectionsCar, "bus" to Icons.Default.DirectionsBus, "fuel" to Icons.Default.LocalGasStation,
    "flight" to Icons.Default.Flight, "home" to Icons.Default.Home, "bolt" to Icons.Default.Bolt,
    "phone" to Icons.Default.PhoneAndroid, "tools" to Icons.Default.Build, "movie" to Icons.Default.Movie,
    "game" to Icons.Default.SportsEsports, "heart" to Icons.Default.Favorite, "gym" to Icons.Default.FitnessCenter,
    "cut" to Icons.Default.ContentCut, "pet" to Icons.Default.Pets, "child" to Icons.Default.ChildCare,
    "people" to Icons.Default.Groups, "gift" to Icons.Default.CardGiftcard, "school" to Icons.Default.School,
    "work" to Icons.Default.Work, "bank" to Icons.Default.AccountBalance, "savings" to Icons.Default.Savings,
    "cash" to Icons.Default.Payments, "receipt" to Icons.Default.Receipt, "star" to Icons.Default.Star,
)

/** What has been picked in the profile on screen. */
var chosenIcons by mutableStateOf(emptyMap<String, String>())

/** Only for real categories, so that other choices are not given a wrong picture. */
fun knownIcon(name: String) = chosenIcons[name]?.let(pictures::get) ?: icons[name]

fun categoryIcon(name: String) = knownIcon(name) ?: Icons.Default.Category

/** The category's picture in an ink circle. */
@Composable
fun CategoryBadge(name: String, size: Dp = 46.dp) {
    Box(Modifier.size(size).background(if (MaterialTheme.colorScheme.background.red < 0.5f) Color(0xFF2C3431) else Ink, CircleShape), Alignment.Center) {
        Icon(categoryIcon(name), name, Modifier.size(size * 0.48f), tint = heroColor)
    }
}
