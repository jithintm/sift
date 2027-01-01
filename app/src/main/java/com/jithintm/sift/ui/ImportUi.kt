package com.jithintm.sift.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.jithintm.sift.core.*

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ImportDialogs(model: AppModel) {
    val close = { model.importing = null }
    when (val state = model.importing) {
        is ImportState.Reading -> Panel("Reading statement", {}, stays = true) { Box(Modifier.fillMaxWidth(), Alignment.Center) { LoadingIndicator(Modifier.size(80.dp)) } }
        is ImportState.Failed -> Message("Couldn't import", state.message, close)
        is ImportState.Password -> {
            var password by remember(state) { mutableStateOf("") }
            Sheet("Statement password", "Open", password.isNotEmpty(), { model.read(state.uri, password) }, close) {
                Note(if (state.wrong) "That password didn't work." else "Your bank's email or download page says what it is. For HDFC account statements it is usually the Customer ID.",
                    if (state.wrong) bad else soft)
                Field(password, { password = it }, label = "Password", secret = true)
            }
        }
        else -> {}
    }
}

/** What an upload would add, before anything is saved. */
@Composable
fun PreviewScreen(model: AppModel, state: ImportState.Preview) {
    val s = state.statement
    val plan = model.plan(state)
    var anyway by remember(s) { mutableStateOf(false) }
    val ready = state.digits.length == 4 && (s.reconciled || anyway)
    BackHandler { model.importing = null }
    Column(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Brush.verticalGradient(0f to washColor, 0.55f to MaterialTheme.colorScheme.background)).navigationBarsPadding()) {
        Header("Looks right?")
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).imePadding().padding(listPadding), listGap) {
            OnHero {
                Text("${state.bank}${if (state.digits.isEmpty()) "" else " ··${state.digits}"}", color = Ink, style = MaterialTheme.typography.labelLarge)
                Text("${plan.added} new", color = Ink, style = MaterialTheme.typography.displayMedium, fontWeight = FontWeight.ExtraBold)
                Text("${day(s.from)} – ${day(s.to)}" + if (plan.duplicates > 0) "\n${plan.duplicates} already saved, skipped" else "", color = Ink)
                Text(if (s.warnings.isEmpty()) "✓ Every row matches the running balance" else "Check the problems below",
                    color = if (s.warnings.isEmpty()) Color(0xFF0F6B4A) else Color(0xFFB3261E), fontWeight = FontWeight.SemiBold)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box16(Modifier.weight(1f)) { Note("Money in", inColor); Text(rupees(plan.moneyIn), style = MaterialTheme.typography.titleLarge, maxLines = 1) }
                Box16(Modifier.weight(1f)) { Note("Money out", outColor); Text(rupees(plan.moneyOut), style = MaterialTheme.typography.titleLarge, maxLines = 1) }
            }
            if (s.warnings.isNotEmpty()) Box16 {
                s.warnings.forEach { Note(it, bad) }
                if (!s.reconciled) Row(verticalAlignment = Alignment.CenterVertically) { Tick(anyway, { anyway = it }, "Add anyway"); Text("Add anyway; I will check them") }
            }
            Box16 {
                Row(verticalAlignment = Alignment.CenterVertically) { Text("Bank", Modifier.weight(1f), color = soft); Pick(state.bank, BANKS, title = "Bank") { model.importing = state.copy(bank = BANKS[it]) } }
                if (model.profiles.size > 1) Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Add to", Modifier.weight(1f), color = soft)
                    Pick(model.profiles.first { it.id == state.profile }.name, model.profiles.map { it.name }) { model.importing = state.copy(profile = model.profiles[it].id) }
                }
                if (s.account.length != 4) Field(state.digits, { v -> model.importing = state.copy(digits = v.filter(Char::isDigit).takeLast(4)) }, label = "Last 4 digits of the account", note = "Not found in the file; type them.")
            }
            if (s.bank == "SBI" || s.bank == "IDFC" || s.bank == "Federal") Note("Reading ${s.bank} statements is new. Compare a few rows with the PDF.")
            Label("First rows read")
            s.rows.take(5).forEach { r ->
                Box16 {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) { Text(Categories.payee(r.narration), fontWeight = FontWeight.SemiBold, maxLines = 1); Note(shortDay(r.date)) }
                        Text((if (r.amount > 0) "+" else "−") + rupees(kotlin.math.abs(r.amount), r.amount % 100 != 0L),
                            color = if (r.amount > 0) inColor else MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.titleMedium)
                    }
                }
            }
        }
        Column(Modifier.padding(16.dp), Arrangement.spacedBy(8.dp)) {
            Button({ model.confirm(state) }, Modifier.fillMaxWidth().heightIn(min = 48.dp), enabled = ready) {
                Text(if (plan.added == 0) "Nothing new — save the covered dates" else "Add ${plan.added} transactions")
            }
            FilledTonalButton({ model.importing = null }, Modifier.fillMaxWidth()) { Text("Cancel") }
        }
    }
}

/** What a Google Pay statement adds: the UPI Lite payments no bank statement lists. */
@Composable
fun WalletPreview(model: AppModel, state: ImportState.Wallet) {
    val s = state.statement
    val plan = model.plan(state)
    BackHandler { model.importing = null }
    Column(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Brush.verticalGradient(0f to washColor, 0.55f to MaterialTheme.colorScheme.background)).navigationBarsPadding()) {
        Header("Google Pay")
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(listPadding), listGap) {
            OnHero {
                Text("UPI Lite and card", color = Ink, style = MaterialTheme.typography.labelLarge)
                Text("${plan.added} new", color = Ink, style = MaterialTheme.typography.displayMedium, fontWeight = FontWeight.ExtraBold)
                Text("${rupees(plan.moneyOut)} spent · ${day(s.from)} – ${day(s.to)}" + if (plan.duplicates > 0) "\n${plan.duplicates} already saved, skipped" else "", color = Ink)
            }
            Box16 {
                if (plan.inBank > 0) Pair2("Already in your bank statement", "${plan.inBank}")
                if (plan.timed > 0) Pair2("Saved ones that get a time", "${plan.timed}")
                if (plan.missing > 0) Pair2("Bank statement not added yet", "${plan.missing}")
                if (plan.card > 0) Pair2("Paid by card, included", "${plan.card}")
                Note("UPI Lite and card payments are added, as no bank lists them. UPI Lite top-ups and card bills are then not counted a second time.")
                if (plan.missing > 0) Note("Add that bank's statement too and those payments will show.")
                if (model.profiles.size > 1) Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Add to", Modifier.weight(1f), color = soft)
                    Pick(model.profiles.first { it.id == state.profile }.name, model.profiles.map { it.name }, title = "Profile") { model.importing = state.copy(profile = model.profiles[it].id) }
                }
            }
            if (plan.added > 0) Label("First payments")
            plan.records.filter { it.kind == Kind.TXN }.take(5).forEach { r ->
                Box16 {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) { Text(Categories.payee(r.str("narration")), fontWeight = FontWeight.SemiBold, maxLines = 1); Note(shortDay(java.time.LocalDate.ofEpochDay(r.long("date")))) }
                        Text(rupees(kotlin.math.abs(r.long("amount"))), style = MaterialTheme.typography.titleMedium)
                    }
                }
            }
        }
        Column(Modifier.padding(16.dp), Arrangement.spacedBy(8.dp)) {
            Button({ model.confirm(state) }, Modifier.fillMaxWidth().height(56.dp)) { Text(when { plan.added > 0 -> "Add ${plan.added} payments"; plan.timed > 0 -> "Add times to ${plan.timed} payments"; else -> "Nothing new — save the covered dates" }) }
            Soft({ model.importing = null }, Modifier.fillMaxWidth().height(52.dp)) { Text("Cancel") }
        }
    }
}

/** What a credit card statement adds. */
@Composable
fun CardPreview(model: AppModel, state: ImportState.Card) {
    val s = state.statement
    val plan = model.plan(state)
    BackHandler { model.importing = null }
    Column(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Brush.verticalGradient(0f to washColor, 0.55f to MaterialTheme.colorScheme.background)).navigationBarsPadding()) {
        Header("Card statement")
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(listPadding), listGap) {
            OnHero {
                Text("${s.card} ··${s.digits}", color = Ink, style = MaterialTheme.typography.labelLarge)
                Text("${plan.added} new", color = Ink, style = MaterialTheme.typography.displayMedium, fontWeight = FontWeight.ExtraBold)
                Text("${day(s.from)} – ${day(s.to)}" + if (plan.duplicates > 0) "\n${plan.duplicates} already saved, skipped" else "", color = Ink)
                Text(if (s.checked) "✓ Rows add up to the statement's totals" else "Rows don't add up to the statement's totals. Compare with the PDF.", color = Ink)
            }
            Box16 {
                if (plan.claimed > 0) Pair2("Already added from Google Pay", "${plan.claimed}")
                if (plan.refunds > 0) Pair2("Refunds linked to their purchase", "${plan.refunds}")
                if (s.due > 0) Pair2("Bill for this statement", rupees(s.due))
                Note("When your bank pays this bill it is not counted again.")
                if (model.profiles.size > 1) Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Add to", Modifier.weight(1f), color = soft)
                    Pick(model.profiles.first { it.id == state.profile }.name, model.profiles.map { it.name }, title = "Profile") { model.importing = state.copy(profile = model.profiles[it].id) }
                }
            }
            Label("On this statement")
            s.rows.filter { !it.payment }.forEach { r ->
                Box16 {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) { Text(Categories.payee("UPI-${r.name}-CARD"), fontWeight = FontWeight.SemiBold, maxLines = 1); Note("${shortDay(r.date)} · ${clockTime(r.time)}") }
                        Text((if (r.amount > 0) "+" else "") + rupees(kotlin.math.abs(r.amount), true), style = MaterialTheme.typography.titleMedium, color = if (r.amount > 0) inColor else MaterialTheme.colorScheme.onSurface)
                    }
                }
            }
        }
        Column(Modifier.padding(16.dp), Arrangement.spacedBy(8.dp)) {
            Button({ model.confirm(state) }, Modifier.fillMaxWidth().height(56.dp)) { Text(if (plan.added > 0) "Add ${plan.added} payments" else "Save statement") }
            Soft({ model.importing = null }, Modifier.fillMaxWidth().height(52.dp)) { Text("Cancel") }
        }
    }
}
