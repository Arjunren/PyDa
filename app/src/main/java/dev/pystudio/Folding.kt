package dev.pystudio

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.*
import java.io.File
import org.json.JSONObject

import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

@Composable fun FoldedSource(doc:Document,info:JSONObject,onClose:()->Unit,jump:(Int)->Unit) {
    val lines=remember(doc.text){doc.text.split('\n')}
    val ranges=remember(info) {
        val arr=info.getJSONArray("folds")
        (0 until arr.length()).associate{val item=arr.getJSONObject(it);item.getInt("startLine") to item.getInt("endLine")}
    }
    val folded=remember(info){mutableStateListOf<Int>()}
    val visible=buildList {
        var i=0
        while(i<lines.size) {
            add(i)
            i=if(i in folded)(ranges[i]?:i)+1 else i+1
        }
    }
    Dialog(onDismissRequest=onClose,properties=DialogProperties(usePlatformDefaultWidth=false)){
        Surface(Modifier.fillMaxSize(),color=colors.background) {
            Column(Modifier.safeDrawingPadding()){
                Strip {
                    Action(Icons.Outlined.Close,"Back to editor",onClose)
                    TextButton({folded.clear();folded.addAll(ranges.keys)}){Text("Fold all")}
                    TextButton({folded.clear()}){Text("Expand")}
                    val defs=info.getJSONArray("definitions")
                    if(defs.length()>0)TextButton({
                        jump(defs.getJSONObject(0).getJSONObject("range").getJSONObject("start").getInt("line"))
                    }){Text("Definition")}
                }
                Hint("Tap a line to edit · Tap a chevron to fold",Modifier.padding(12.dp))
                LazyColumn {
                    items(visible,key={it}){n->
                        Row(Modifier.fillMaxWidth().clickable{jump(n)},verticalAlignment=Alignment.CenterVertically){
                            if(n in ranges)Action(if(n in folded) Icons.Outlined.ChevronRight else Icons.Outlined.ExpandMore,"Fold block"){
                                if(!folded.remove(n))folded.add(n)
                            } else Spacer(Modifier.width(42.dp))
                            Hint((n+1).toString(),Modifier.width(36.dp))
                            Text(lines[n]+if(n in folded)"  …" else "",Modifier.padding(vertical=6.dp),
                                fontFamily=mono,maxLines=1,overflow=TextOverflow.Ellipsis,fontSize=14.sp)
                        }
                    }
                }
            }
        }
    }
}
