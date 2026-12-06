package com.ScienceFiction.DronePassAndroid.ui.component

import androidx.annotation.ArrayRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ScienceFiction.DronePassAndroid.ui.theme.IosSecondaryLabel

/**
 * 개조식 설명 한 묶음: 상황 제목(없을 수 있음) + 글머리 줄.
 * 글자는 줄마다 string-array 의 item 하나라서, 문구가 확정되면 item 만 바꾸면 된다.
 */
internal data class BulletBlockRes(
    @StringRes val heading: Int?,
    @ArrayRes val lines: Int,
)

/** 이 접두어로 시작하는 줄은 바로 위 줄에 딸린 하위 줄로 들여 그린다. */
internal const val SubBulletPrefix = "- "

internal data class BulletLine(val text: String, val isSub: Boolean)

internal fun bulletLinesOf(items: List<String>): List<BulletLine> = items.map { item ->
    if (item.startsWith(SubBulletPrefix)) {
        BulletLine(item.removePrefix(SubBulletPrefix), isSub = true)
    } else {
        BulletLine(item, isSub = false)
    }
}

/**
 * 글머리 줄. 글머리표와 글자를 나눠 그려 줄이 넘어가도 둘째 줄이 글자 시작에 맞는다.
 * TalkBack 은 줄 하나를 한 항목으로 읽고 글머리표는 읽지 않는다.
 */
@Composable
internal fun BulletLines(
    lines: List<String>,
    modifier: Modifier = Modifier,
    fontSize: TextUnit = 13.sp,
    lineHeight: TextUnit = 18.sp,
    color: Color = IosSecondaryLabel,
    lineSpacing: Dp = 3.dp,
) {
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(lineSpacing)) {
        bulletLinesOf(lines).forEach { line ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = if (line.isSub) BulletWidth else 0.dp)
                    .semantics(mergeDescendants = true) {},
            ) {
                Text(
                    text = if (line.isSub) "◦" else "•",
                    fontSize = fontSize,
                    lineHeight = lineHeight,
                    color = color,
                    modifier = Modifier
                        .width(BulletWidth)
                        .clearAndSetSemantics {},
                )
                Text(
                    text = line.text,
                    fontSize = fontSize,
                    lineHeight = lineHeight,
                    color = color,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

/** 상황 제목과 글머리 줄 묶음을 차례로 그린다. 제목은 굵게, TalkBack 에는 제목으로 알린다. */
@Composable
internal fun BulletBlocks(
    blocks: List<BulletBlockRes>,
    modifier: Modifier = Modifier,
    fontSize: TextUnit = 13.sp,
    lineHeight: TextUnit = 18.sp,
    color: Color = IosSecondaryLabel,
    headingColor: Color = color,
) {
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        blocks.forEach { block ->
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                block.heading?.let { headingRes ->
                    Text(
                        text = stringResource(headingRes),
                        fontSize = fontSize,
                        lineHeight = lineHeight,
                        fontWeight = FontWeight.SemiBold,
                        color = headingColor,
                        modifier = Modifier.semantics { heading() },
                    )
                }
                BulletLines(
                    lines = stringArrayResource(block.lines).toList(),
                    fontSize = fontSize,
                    lineHeight = lineHeight,
                    color = color,
                )
            }
        }
    }
}

private val BulletWidth = 14.dp
