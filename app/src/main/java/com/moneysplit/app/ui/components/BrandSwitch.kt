package com.moneysplit.app.ui.components

import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import com.moneysplit.app.ui.theme.BrandColors

@Composable
fun BrandSwitch(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    Switch(
        checked = checked,
        onCheckedChange = onCheckedChange,
        modifier = modifier,
        enabled = enabled,
        thumbContent = {
            Icon(
                imageVector = if (checked) Icons.Rounded.Check else Icons.Rounded.Close,
                contentDescription = if (checked) "Attivo" else "Disattivo",
                modifier = Modifier.size(SwitchDefaults.IconSize)
            )
        },
        colors = SwitchDefaults.colors(
            checkedThumbColor = Color.White,
            checkedTrackColor = BrandColors.Primary,
            checkedBorderColor = BrandColors.Primary,
            checkedIconColor = BrandColors.PrimaryDark,
            uncheckedThumbColor = Color.White,
            uncheckedTrackColor = BrandColors.SwitchTrackOff,
            uncheckedBorderColor = BrandColors.SwitchBorderOff,
            uncheckedIconColor = BrandColors.TextSecondary,
            disabledCheckedThumbColor = Color.White.copy(alpha = 0.8f),
            disabledCheckedTrackColor = BrandColors.Primary.copy(alpha = 0.45f),
            disabledUncheckedThumbColor = Color.White.copy(alpha = 0.8f),
            disabledUncheckedTrackColor = BrandColors.Border
        )
    )
}
