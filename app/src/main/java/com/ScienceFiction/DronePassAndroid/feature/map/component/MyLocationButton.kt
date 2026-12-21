package com.ScienceFiction.DronePassAndroid.feature.map.component

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.ScienceFiction.DronePassAndroid.R
import com.ScienceFiction.DronePassAndroid.feature.map.MapBottomContentPadding

/**
 * '내 위치' 버튼. 네이버 SDK 현재 위치 버튼(`navermap_map_controls_view`)과 같은 자리·모양: 왼쪽 10dp, 지도 콘텐츠
 * 하단 패딩 위 42dp, 52dp 아이콘. 3.6.8(D-115)부터 SDK 버튼(누를 때마다 따라가기·나침반 모드로 바뀜)은 쓰지 않는다.
 * 누를 때 한 번만 기기 위치로 옮긴다. 쓸 수 있는 사람에게만 그린다(D-118 가1안, 동의 안내 버튼은 없앴다).
 */
internal val MyLocationButtonStartPadding = 10.dp
internal val MyLocationButtonBottomPadding = MapBottomContentPadding + 42.dp
internal val MyLocationButtonSize = 52.dp

@Composable
internal fun MyLocationButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    Image(
        painter = painterResource(
            if (pressed) {
                com.naver.maps.map.R.drawable.navermap_location_none_pressed
            } else {
                com.naver.maps.map.R.drawable.navermap_location_none_normal
            },
        ),
        contentDescription = stringResource(R.string.location_current_location_button),
        modifier = modifier
            .padding(start = MyLocationButtonStartPadding, bottom = MyLocationButtonBottomPadding)
            .size(MyLocationButtonSize)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                role = Role.Button,
                onClick = onClick,
            ),
    )
}
