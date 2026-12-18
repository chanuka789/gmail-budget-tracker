package com.chanuka.tally.ui.sheets

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.chanuka.tally.domain.Category
import com.chanuka.tally.ui.LocalSnackbar
import com.chanuka.tally.ui.LocalTally
import com.chanuka.tally.ui.components.CategoryIcon
import com.chanuka.tally.ui.components.PrimaryButton
import com.chanuka.tally.ui.components.SecondaryButton
import com.chanuka.tally.ui.components.TallyDialog
import com.chanuka.tally.ui.components.TallySheet
import com.chanuka.tally.ui.components.ThinDivider
import com.chanuka.tally.ui.components.pressable
import com.chanuka.tally.ui.theme.LocalTallyColors
import com.chanuka.tally.ui.theme.Lucide
import kotlinx.coroutines.launch

/** Every category: the eight built-in ones, then yours, which you can rename, recolour or remove. */
@Composable
fun CategoriesSheet(onDismiss: () -> Unit) {
    val tally = LocalTally.current
    val c = LocalTallyColors.current
    var editing by remember { mutableStateOf<Category?>(null) }
    var adding by remember { mutableStateOf(false) }
    TallySheet(onDismiss) {
        SheetTitle("Categories", "Add your own for spending the built-in ones don't fit. Tap one of yours to rename or remove it.")
        Spacer(Modifier.height(8.dp))
        Category.entries.forEachIndexed { i, cat ->
            if (i > 0) ThinDivider()
            Row(
                Modifier.fillMaxWidth().let { if (cat.custom) it.pressable { editing = cat } else it }.padding(vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CategoryIcon(cat, 38.dp)
                Spacer(Modifier.width(12.dp))
                Text(cat.label, style = MaterialTheme.typography.titleSmall, color = c.ink, modifier = Modifier.weight(1f))
                if (cat.custom) Icon(Lucide.PencilLine, "Edit ${cat.label}", tint = c.soft, modifier = Modifier.size(17.dp))
                else Text("Built in", style = MaterialTheme.typography.bodySmall, color = c.soft)
            }
        }
        Spacer(Modifier.height(18.dp))
        PrimaryButton("Add a category", { adding = true }, Modifier.fillMaxWidth(), icon = Lucide.Plus)
        // Read so the list redraws when a category is added or changed.
        tally.categories.size
    }
    if (adding) CategoryEditSheet(null, onDone = { adding = false })
    editing?.let { cat -> CategoryEditSheet(cat, onDone = { editing = null }) }
}

/** Name and colour for a new category, or changes to one of yours. [onDone] gets the saved category. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CategoryEditSheet(existing: Category?, onDone: (Category?) -> Unit) {
    val tally = LocalTally.current
    val c = LocalTallyColors.current
    val scope = rememberCoroutineScope()
    val snackbar = LocalSnackbar.current
    var name by remember { mutableStateOf(existing?.label ?: "") }
    var colour by remember { mutableStateOf(existing?.argb ?: Category.palette[(tally.categories.size) % Category.palette.size]) }
    var confirmRemove by remember { mutableStateOf(false) }
    val taken = Category.find(name)?.let { it != existing } == true
    TallySheet({ onDone(null) }) {
        SheetTitle(if (existing == null) "New category" else "Edit category", if (existing == null) "Like Gym, Kids or Travel." else "Payments in it keep it.")
        TallyField(name, { name = it.take(24) }, "Name", hint = "Category name", error = if (taken) "There's already a category with this name" else null)
        com.chanuka.tally.ui.sheets.FieldLabel("Colour")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Category.palette.forEachIndexed { i, argb ->
                val chosen = argb == colour
                Box(
                    Modifier.size(38.dp).clip(CircleShape).background(Color(argb))
                        .border(if (chosen) 3.dp else 0.dp, if (chosen) c.ink.copy(alpha = 0.7f) else Color.Transparent, CircleShape)
                        .pressable { colour = argb }.semantics { contentDescription = "Colour ${i + 1}" },
                    contentAlignment = Alignment.Center,
                ) { if (chosen) Icon(Lucide.Check, null, tint = Color.White, modifier = Modifier.size(18.dp)) }
            }
        }
        Spacer(Modifier.height(22.dp))
        PrimaryButton(if (existing == null) "Add category" else "Save", {
            val repo = tally.repo
            if (existing == null) {
                val made = repo?.addCategory(name, colour)
                scope.launch { snackbar.showSnackbar(if (made != null) "${made.label} added" else "That name is taken") }
                onDone(made)
            } else {
                val ok = repo?.editCategory(existing, name, colour) == true
                scope.launch { snackbar.showSnackbar(if (ok) "Saved" else "That name is taken") }
                onDone(if (ok) Category.valueOf(existing.name) else null)
            }
        }, Modifier.fillMaxWidth(), enabled = name.isNotBlank() && !taken)
        if (existing != null) {
            Spacer(Modifier.height(8.dp))
            SecondaryButton("Remove category", { confirmRemove = true }, Modifier.fillMaxWidth(), danger = true)
        }
    }
    if (confirmRemove && existing != null) TallyDialog(
        "Remove ${existing.label}?",
        "Its payments and subscriptions move to Other, and its budget is removed. Nothing else changes.",
        "Remove",
        onConfirm = {
            confirmRemove = false
            scope.launch { tally.repo?.removeCategory(existing); snackbar.showSnackbar("${existing.label} removed") }
            onDone(null)
        },
        onDismiss = { confirmRemove = false }, destructive = true,
    )
}
