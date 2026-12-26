package com.epgtoday.tv.ui.components

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.EmojiFoodBeverage
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.epgtoday.tv.billing.TipCatalog
import com.epgtoday.tv.billing.TipOption
import com.epgtoday.tv.ui.LocalAdaptiveLayout
import com.epgtoday.tv.ui.theme.TvPalette

/**
 * TV-safe & phone-friendly "Buy Me a Tea" modal matching VPN Stream Checker's PayPal.Me tip jar.
 * 100% voluntary, zero locked features, opens PayPal.Me externally with clipboard fallback on TVs
 * without a browser installed.
 */
@Composable
fun TipJarOverlay(
    onClose: () -> Unit
) {
    val context = LocalContext.current
    val adaptive = LocalAdaptiveLayout.current
    val initialFocusRequester = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        runCatching { initialFocusRequester.requestFocus() }
    }

    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnBackPress = true,
            dismissOnClickOutside = true
        )
    ) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.82f))
            .padding(if (adaptive.isCompactPhone) 14.dp else 36.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth(if (adaptive.isCompactPhone) 0.98f else 0.72f)
                .clip(RoundedCornerShape(20.dp))
                .background(
                    Brush.verticalGradient(
                        listOf(Color(0xFF17253D), TvPalette.Surface)
                    )
                )
                .padding(if (adaptive.isCompactPhone) 18.dp else 22.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.EmojiFoodBeverage,
                        contentDescription = null,
                        tint = TvPalette.Gold,
                        modifier = Modifier.size(26.dp)
                    )
                    Text(
                        text = "Buy Me a Tea",
                        style = MaterialTheme.typography.headlineMedium.copy(
                            fontSize = if (adaptive.isCompactPhone) 21.sp else 24.sp
                        )
                    )
                }

                UniversalOutlinedButton(onClick = onClose) {
                    Icon(Icons.Default.Close, contentDescription = "Close", modifier = Modifier.size(16.dp))
                    if (!adaptive.isCompactPhone) {
                        Spacer(Modifier.width(6.dp))
                        Text("Close", maxLines = 1, softWrap = false)
                    }
                }
            }

            Text(
                text = "WatchIT is 100% free with zero ads. If it helped you find something great to watch today, an optional tip via PayPal.Me helps support updates — no features are locked.",
                style = MaterialTheme.typography.bodyMedium,
                color = TvPalette.TextSecondary
            )

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(TvPalette.Canvas.copy(alpha = 0.8f))
                    .padding(vertical = 8.dp, horizontal = 14.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "paypal.me/${TipCatalog.PAYPAL_HANDLE}",
                    color = TvPalette.Accent,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center
                )
            }

            if (adaptive.isCompactPhone) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    TipCatalog.options.forEach { option ->
                        TipOptionCard(
                            option = option,
                            onClick = {
                                onClose()
                                openExternalTipUrl(context, option.url)
                            }
                        )
                    }
                }
            } else {
                // 2x2 grid on TV / tablets so every option plus Copy Link & Close fit cleanly inside 1080p TV height
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    TipCatalog.options.chunked(2).forEach { rowOptions ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            rowOptions.forEach { option ->
                                TipOptionCard(
                                    option = option,
                                    modifier = Modifier.weight(1f),
                                    onClick = {
                                        onClose()
                                        openExternalTipUrl(context, option.url)
                                    }
                                )
                            }
                            if (rowOptions.size == 1) {
                                Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                }
            }

            Text(
                text = "Opens PayPal.Me directly in your browser. 100% optional peer-to-peer tip — never recurring.",
                color = TvPalette.TextMuted,
                fontSize = 11.sp
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                UniversalPrimaryButton(
                    onClick = { copyTipLink(context, TipCatalog.PAYPAL_BASE_URL) },
                    modifier = Modifier.focusRequester(initialFocusRequester)
                ) {
                    Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Copy Link", fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                }

                UniversalOutlinedButton(onClick = onClose) {
                    Text("Close", maxLines = 1, softWrap = false)
                }
            }
        }
    }
    }
}

@Composable
private fun TipOptionCard(
    option: TipOption,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    UniversalClickableSurface(
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        containerColor = TvPalette.SurfaceElevated,
        focusedContainerColor = TvPalette.SurfaceHighlight,
        contentColor = TvPalette.TextPrimary,
        focusedContentColor = TvPalette.TextPrimary,
        borderColor = TvPalette.BorderSubtle,
        focusedBorderColor = TvPalette.Gold,
        borderWidth = 1.dp,
        focusedBorderWidth = 2.dp,
        focusedScale = 1.02f
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(text = option.emoji, fontSize = 22.sp)
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = option.title,
                        style = MaterialTheme.typography.titleMedium.copy(fontSize = 15.sp)
                    )
                    Text(
                        text = option.subtitle,
                        color = TvPalette.TextMuted,
                        fontSize = 12.sp
                    )
                }
            }

            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(TvPalette.Gold.copy(alpha = 0.2f))
                    .padding(horizontal = 12.dp, vertical = 6.dp)
            ) {
                Text(
                    text = option.amountLabel,
                    color = TvPalette.Gold,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

private fun openExternalTipUrl(context: Context, url: String) {
    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    try {
        context.startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        copyTipLink(context, url)
        Toast.makeText(
            context,
            "No browser available on TV — copied $url to clipboard",
            Toast.LENGTH_LONG
        ).show()
    } catch (_: Exception) {
        copyTipLink(context, url)
    }
}

private fun copyTipLink(context: Context, url: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
    cm?.setPrimaryClip(ClipData.newPlainText("PayPal.Me Link", url))
    Toast.makeText(context, "Copied PayPal.Me link: $url", Toast.LENGTH_SHORT).show()
}
