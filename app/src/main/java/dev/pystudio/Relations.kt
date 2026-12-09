package dev.pystudio

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.*
import kotlinx.coroutines.*
import org.json.JSONObject

@Composable fun RelationshipPanel(s:Studio){
    val file=s.db
    var diagram by remember(file){mutableStateOf<JSONObject?>(null)}
    var scale by remember{mutableFloatStateOf(1f)}
    var query by remember(file){mutableStateOf("")}
    LaunchedEffect(file,s.revision){if(file!=null)try{
        diagram=withContext(Dispatchers.IO){s.query(file,JSONObject().put("action","relations"))}
    }catch(e:Exception){s.message=e.message.orEmpty()}}
    Column(Modifier.fillMaxSize().padding(8.dp)){
        Strip{
            TextButton({s.page=Page.Data}){Text(file?.name?:"Choose database")}
            TextButton({scale=(scale-.15f).coerceAtLeast(.55f)}){Text("−")}
            TextButton({scale=(scale+.15f).coerceAtMost(1.8f)}){Text("+")}
            TextButton({s.revision++}){Text("Refresh")}
        }
        if(query.isNotEmpty())androidx.compose.foundation.text.selection.SelectionContainer{Text(query,fontFamily=mono,fontSize=12.sp)}
        val model=diagram?:return@Column
        val tables=model.getJSONArray("tables").strings()
        val edges=model.getJSONArray("edges")
        if(tables.isEmpty()){Hint("No tables in this database");return@Column}
        Hint("Tap a foreign key below the diagram to preview its JOIN.")
        Box(Modifier.weight(1f).horizontalScroll(rememberScrollState()).verticalScroll(rememberScrollState())){
            val pitch=74*scale;val w=190*scale
            val accent=colors.secondary
            Box(Modifier.size((w+72*scale+edges.length()*9*scale).dp,(tables.size*pitch+12*scale).dp)){
                Canvas(Modifier.fillMaxSize()){
                    for(i in 0 until edges.length()){
                        val edge=edges.getJSONObject(i)
                        val a=tables.indexOf(edge.getString("source"));val b=tables.indexOf(edge.getString("target"));if(b<0)continue
                        val start=w.dp.toPx();val x=start+((18+9*i)*scale).dp.toPx()
                        val y1=((a+.36f)*pitch).dp.toPx();val y2=((b+.54f)*pitch).dp.toPx()
                        val points=listOf(Offset(start,y1),Offset(x,y1),Offset(x,y2),Offset(start,y2))
                        points.zipWithNext().forEach{(p,q)->drawLine(accent,p,q,2.dp.toPx())}
                        drawCircle(accent,3.dp.toPx(),Offset(start,y2))
                    }
                }
                tables.forEachIndexed{i,name->Surface(Modifier.offset(y=(i*pitch+5*scale).dp).size(w.dp,(pitch-12*scale).dp),color=colors.surfaceVariant){
                    Column(Modifier.padding((7*scale).dp)){Text(name,fontFamily=mono,fontSize=(14*scale).sp,maxLines=1)
                        Text(model.getJSONObject("columns").getJSONArray(name).strings().joinToString(", "),fontSize=(11*scale).sp,maxLines=1)}
                }}
            }
        }
        Column(Modifier.heightIn(max=150.dp).verticalScroll(rememberScrollState())){
            for(i in 0 until edges.length()){
                val e=edges.getJSONObject(i)
                TextButton({query=e.getString("sql")}){Text(e.getString("label"))}
            }
            if(edges.length()==0)Hint("No declared foreign keys")
        }
    }
}
