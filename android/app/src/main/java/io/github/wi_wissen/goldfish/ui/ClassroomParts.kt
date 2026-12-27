package io.github.wi_wissen.goldfish.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import io.github.wi_wissen.goldfish.R
import io.github.wi_wissen.goldfish.classroom.Block
import io.github.wi_wissen.goldfish.classroom.Frame
import io.github.wi_wissen.goldfish.classroom.ShownPicture
import io.github.wi_wissen.goldfish.classroom.Sign
import io.github.wi_wissen.goldfish.classroom.toBitmap
import kotlin.math.min
import kotlin.math.roundToInt

fun Sign.icon(): Int = when (this) {
    Sign.QUESTION -> R.drawable.sign_question
    Sign.THUMBS_UP -> R.drawable.sign_thumbs_up
    Sign.THUMBS_DOWN -> R.drawable.sign_thumbs_down
    Sign.DONE -> R.drawable.sign_done
    Sign.BREAK -> R.drawable.sign_break
    Sign.SLOWER -> R.drawable.sign_slower
    Sign.FASTER -> R.drawable.sign_faster
}

@Composable
fun Sign.label(): String = if (LocalConfiguration.current.locales[0].language == "de") de else en

fun Block.icon(): Int = when (this) {
    Block.INTERNET -> R.drawable.block_internet
    Block.WEBFILTER -> R.drawable.block_webfilter
    Block.DRIVES -> R.drawable.block_drives
    Block.LOCALSEND -> R.drawable.block_localsend
    Block.STORAGE -> R.drawable.block_storage
    Block.MEDIA -> R.drawable.block_media
}

fun Block.text(): Int = when (this) {
    Block.INTERNET -> R.string.block_internet
    Block.WEBFILTER -> R.string.block_webfilter
    Block.DRIVES -> R.string.block_drives
    Block.LOCALSEND -> R.string.block_localsend
    Block.STORAGE -> R.string.block_storage
    Block.MEDIA -> R.string.block_media
}

/** "Fernansicht aktiv", orange "Fernsteuerung aktiv" while someone controls. A tap opens "Melden". */
@Composable
fun ViewedPill(controlled: Boolean, sign: Sign?, onClick: () -> Unit) {
    Surface(
        Modifier.padding(4.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onClick),
        color = if (controlled) Brand.Orange else Brand.Navy,
        contentColor = if (controlled) Brand.DeepNavy else Color.White,
        shape = CircleShape,
        border = BorderStroke(1.dp, if (controlled) Brand.DeepNavy else Color.White.copy(alpha = 0.55f)),
        shadowElevation = 3.dp,
    ) {
        Row(
            Modifier.heightIn(min = 36.dp).padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(painterResource(R.drawable.ic_eye), null, Modifier.size(18.dp))
            Text(
                stringResource(if (controlled) R.string.control_active else R.string.view_active),
                style = MaterialTheme.typography.labelLarge,
            )
            if (sign != null) Icon(painterResource(sign.icon()), sign.label(), Modifier.size(18.dp), tint = if (controlled) Brand.DeepNavy else Brand.Amber)
        }
    }
}

/** "Melden": a tap raises a sign, a tap on the raised one takes it back. Below: what is blocked. */
@Composable
fun SignMenu(raised: Sign?, blocks: Set<Block>, onSign: (Sign?) -> Unit) {
    Surface(
        Modifier.padding(4.dp).width(300.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(20.dp),
        shadowElevation = 6.dp,
    ) {
        Column(Modifier.padding(vertical = 8.dp)) {
            Text(
                stringResource(R.string.sign_menu),
                Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.titleSmall,
            )
            Sign.entries.forEach { sign ->
                Row(
                    Modifier.fillMaxWidth()
                        .background(if (sign == raised) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
                        .clickable(role = Role.Button) { onSign(if (sign == raised) null else sign) }
                        .heightIn(min = 48.dp).padding(horizontal = 20.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(painterResource(sign.icon()), null, Modifier.size(22.dp))
                    Text(sign.label(), Modifier.weight(1f).padding(horizontal = 16.dp))
                    if (sign == raised) Icon(Icons.Filled.Check, null, Modifier.size(20.dp))
                }
            }
            if (blocks.isNotEmpty()) {
                Box(Modifier.padding(horizontal = 20.dp, vertical = 8.dp).fillMaxWidth().background(MaterialTheme.colorScheme.outlineVariant).heightIn(1.dp, 1.dp))
                blocks.sorted().forEach { BlockRow(it, Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) }
            }
        }
    }
}

@Composable
private fun BlockRow(block: Block, modifier: Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Icon(painterResource(block.icon()), null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            stringResource(block.text()),
            Modifier.padding(start = 18.dp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

/** The blocks on the start screen, where a pupil wonders why something does not work. */
@Composable
fun BlockMarks(blocks: Set<Block>, color: Color) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        blocks.sorted().forEach {
            Icon(painterResource(it.icon()), stringResource(it.text()), Modifier.size(22.dp), tint = color)
        }
    }
}

@Composable
fun RebootNotice(seconds: Int) {
    Surface(Modifier.padding(4.dp), color = Brand.Amber, contentColor = Brand.DeepNavy, shape = RoundedCornerShape(16.dp), shadowElevation = 6.dp) {
        Row(Modifier.padding(horizontal = 20.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Warning, null)
            Text(stringResource(R.string.reboot_notice, seconds.toString()), Modifier.padding(start = 12.dp))
        }
    }
}

/** A picture as large as it fits, in the middle. */
@Composable
fun FramePicture(frame: Frame, modifier: Modifier = Modifier) {
    val image = remember(frame) { frame.toBitmap().asImageBitmap() }
    Canvas(modifier) {
        val scale = min(size.width / image.width, size.height / image.height)
        val width = (image.width * scale).roundToInt()
        val height = (image.height * scale).roundToInt()
        drawImage(
            image,
            dstOffset = IntOffset(((size.width - width) / 2).roundToInt(), ((size.height - height) / 2).roundToInt()),
            dstSize = IntSize(width, height),
            filterQuality = FilterQuality.Medium,
        )
    }
}

/** "Bildschirm zeigen", in full size. */
@Composable
fun ShownScreen(picture: ShownPicture) {
    val text = stringResource(R.string.shown_from, picture.teacher)
    Box(Modifier.fillMaxSize().background(Color.Black).semantics { contentDescription = text }) {
        FramePicture(picture.frame, Modifier.fillMaxSize())
    }
}

/** "Bildschirm zeigen" as a window; [head] carries the gesture that moves it. */
@Composable
fun ShownWindow(picture: ShownPicture, head: Modifier, onClose: () -> Unit) {
    Surface(
        Modifier.fillMaxSize().padding(4.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(16.dp),
        shadowElevation = 6.dp,
    ) {
        Column {
            Row(head.fillMaxWidth().padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.shown_from, picture.teacher),
                    Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.titleSmall,
                )
                val close = stringResource(R.string.close)
                IconButton(onClose, Modifier.semantics { contentDescription = close }) { Icon(Icons.Filled.Close, null) }
            }
            FramePicture(picture.frame, Modifier.fillMaxSize().background(Color.Black))
        }
    }
}
