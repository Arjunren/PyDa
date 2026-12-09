package dev.pystudio
import android.content.Intent
import android.net.Uri
import androidx.compose.animation.core.*
import androidx.compose.runtime.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.*
import kotlinx.coroutines.delay

@Composable fun LaunchBrand(cold:Boolean, content:@Composable ()->Unit){
    var visible by remember{mutableStateOf(cold)}
    val reveal=remember{Animatable(0f)}
    val motion = android.animation.ValueAnimator.areAnimatorsEnabled()
    LaunchedEffect(cold){if(cold){delay(3000);visible=false}}
    LaunchedEffect(motion){if(motion) reveal.animateTo(1f,tween(950,easing=FastOutSlowInEasing)) else reveal.snapTo(1f)}
    if(!visible)content() else Box(Modifier.fillMaxSize().background(Color(0xff090e1b)),contentAlignment=Alignment.Center){
        Column(Modifier.graphicsLayer{alpha=reveal.value;scaleX=.86f+.14f*reveal.value;scaleY=scaleX},horizontalAlignment=Alignment.CenterHorizontally){
            Image(painterResource(R.drawable.pyda_icon),null,Modifier.size(104.dp))
            Text(androidx.compose.ui.res.stringResource(R.string.app_name),color=Color.White,fontSize=30.sp)
            Text("Python Development Anywhere",color=Color(0xffa5b6ca),fontSize=14.sp)
            Spacer(Modifier.height(22.dp))
            Box(Modifier.width(96.dp).height(3.dp).background(Color(0xff233347))) {
                val sweep = remember { Animatable(if(motion) 0f else 1f) }
                LaunchedEffect(motion) {
                    if(motion) sweep.animateTo(1f,tween(2600,easing=LinearOutSlowInEasing)) else sweep.snapTo(1f)
                }
                Spacer(Modifier.fillMaxWidth(sweep.value).fillMaxHeight().background(Color(0xff60debd)))
            }
        }
    }
}
@Composable fun Credit(){
    val ctx=LocalContext.current
    Row(Modifier.clickable{ctx.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse("https://github.com/Arjunren")))}.padding(12.dp),verticalAlignment=Alignment.CenterVertically){
        Icon(painterResource(R.drawable.github_mark),"GitHub",Modifier.size(20.dp))
        Spacer(Modifier.width(8.dp));Text("Arjunrenvon")
    }
}
