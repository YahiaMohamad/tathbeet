package com.tathbeet.app

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** شاشة الافتتاح: اللوجو، وتحته اسم التطبيق، وتحته جملة التسمية */
@Composable
internal fun Splash() {
    Column(
        Modifier.fillMaxSize().background(colorResource(R.color.ic_bg)).testTag("splash"),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
    ) {
        Image(painterResource(R.drawable.ic_launcher_foreground), null, Modifier.size(220.dp))
        Text("تثبيت", fontFamily = Plex, fontSize = 40.sp, fontWeight = FontWeight.Bold, color = Color(0xFFFFF8E6))
        Spacer(Modifier.height(8.dp))
        Text(SLOGAN, fontFamily = Plex, fontSize = 20.sp, color = Color(0xFFF2C14E))
    }
}
