package com.inkrest.app.ui.components

import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.inkrest.app.R
import com.inkrest.app.engine.RecoveryVariant

@Composable
fun recoveryVariantLabel(variant: RecoveryVariant): String = stringResource(
    when (variant) {
        RecoveryVariant.NATURAL -> R.string.natural
        RecoveryVariant.INK_ENHANCED -> R.string.ink_enhanced
        RecoveryVariant.PENCIL_ENHANCED -> R.string.pencil_enhanced
    },
)

@Composable
fun recoveryVariantDescription(variant: RecoveryVariant): String = stringResource(
    when (variant) {
        RecoveryVariant.NATURAL -> R.string.variant_desc_natural
        RecoveryVariant.INK_ENHANCED -> R.string.variant_desc_ink
        RecoveryVariant.PENCIL_ENHANCED -> R.string.variant_desc_pencil
    },
)

@Composable
fun VariantChoiceChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val leadingIcon: (@Composable () -> Unit)? = if (selected) {
        {
            Icon(
                imageVector = Icons.Filled.Check,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
            )
        }
    } else {
        null
    }
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { androidx.compose.material3.Text(text = label) },
        leadingIcon = leadingIcon,
        modifier = modifier,
    )
}
