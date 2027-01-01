package com.jithintm.sift.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.jithintm.sift.R
import com.jithintm.sift.core.State
import com.jithintm.sift.data.Cloud

@Composable
private fun Point(icon: ImageVector, title: String, text: String) = Box16 {
    Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
        Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.primaryContainer) { Icon(icon, null, Modifier.padding(10.dp), tint = accent) }
        Column { Text(title, fontWeight = FontWeight.Bold); Note(text) }
    }
}

/** What someone sees before the first statement. */
@Composable
fun Welcome(model: AppModel, add: () -> Unit) {
    val signIn = rememberSignIn(model)
    val waiting = model.hub.profiles.values.any { it.state == State.WAITING }
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(listPadding), listGap) {
            OnHero {
                Image(painterResource(R.drawable.ic_fore), null, Modifier.size(84.dp).clip(RoundedCornerShape(20.dp)).background(Ink))
                Text("Your statement,\nsorted.", color = Ink, style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.ExtraBold)
                Text("Add a savings statement PDF from HDFC, SBI, IDFC FIRST or Federal, then your HDFC card and Google Pay statements.", color = Ink, style = MaterialTheme.typography.bodyLarge)
            }
            Point(Icons.Default.Category, "Sorted for you", "Payments get names and categories")
            Point(Icons.Default.DoneAll, "No double counting", "Upload overlapping months any time")
            Point(Icons.Default.Lock, "Read on this phone", "The PDF is read here, not uploaded")
        }
        Button(add, Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 0.dp).height(60.dp)) {
            Icon(Icons.Default.UploadFile, null); Text("  Choose PDF", style = MaterialTheme.typography.titleMedium)
        }
        // Someone who has been invited, or has a second phone, has no PDF to add.
        Box(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 112.dp)) {
            if (Cloud.available) Soft({ if (model.hub.me == null) signIn() else model.open(Screen.Profiles) }, Modifier.fillMaxWidth()) {
                Text(if (waiting) "Waiting to be allowed. Show my code" else if (model.hub.me == null) "Already use Sift, or invited? Sign in" else "Signed in. Profiles and sharing")
            }
        }
    }
}
