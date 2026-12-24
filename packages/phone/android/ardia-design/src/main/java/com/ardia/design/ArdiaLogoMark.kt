package com.ardia.design

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource

@Composable
fun ArdiaLogoMark(modifier: Modifier = Modifier) {
    Image(painterResource(R.drawable.ventus_logo), contentDescription = null, modifier = modifier.aspectRatio(1f))
}
