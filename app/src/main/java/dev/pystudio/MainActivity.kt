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

import android.os.Bundle
import android.net.*
import android.content.Context
import androidx.activity.ComponentActivity
import androidx.activity.compose.*
import androidx.activity.viewModels
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.ui.platform.LocalConfiguration

class MainActivity : ComponentActivity() {
    private val studio by viewModels<Studio>()
    override fun dispatchKeyShortcutEvent(event:android.view.KeyEvent):Boolean {
        if(event.isCtrlPressed && event.isShiftPressed && event.keyCode==android.view.KeyEvent.KEYCODE_P){
            studio.page=Page.Palette
            return true
        }
        return super.dispatchKeyShortcutEvent(event)
    }
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val showSplash = state == null && !launched
        launched = true
        setContent { LaunchBrand(showSplash) { Workspace(studio) } }
    }
    private companion object { var launched = false }
    override fun onStart() {
        super.onStart()
        studio.checkForUpdate()
    }
    override fun onStop() {
        studio.guard { studio.saveAll() }
        super.onStop()
    }
}

private val night = darkColorScheme(
    background = Color(0xff0c111a), surface = Color(0xff121a26),
    surfaceVariant = Color(0xff1a2636), onSurfaceVariant = Color(0xff9daec3),
    primary = Color(0xff76baff), onPrimary = Color(0xff082846),
    secondary = Color(0xff60debd), outline = Color(0xff405066),
    secondaryContainer = Color(0xff203954), onSecondaryContainer = Color(0xffa3cdff),
    onBackground = Color(0xffe5edf9), onSurface = Color(0xffe5edf9)
)
private val day = lightColorScheme(primary=Color(0xff125895), secondary=Color(0xff006953),
    background=Color(0xfff5f8fd), surface=Color.White, surfaceVariant=Color(0xffe5edf7))
val colors @Composable get() = MaterialTheme.colorScheme
val mono = FontFamily.Monospace
val Page.icon: ImageVector get() = when(this) {
    Page.Home -> Icons.Outlined.Home
    Page.Files -> Icons.Outlined.Folder
    Page.Editor -> Icons.Outlined.Code
    Page.Terminal -> Icons.Outlined.Terminal
    Page.Data -> Icons.Outlined.Storage
    Page.Cloud -> Icons.Outlined.Cloud
    Page.Packages -> Icons.Outlined.Inventory2
    Page.Settings -> Icons.Outlined.Settings
    Page.Tools -> Icons.Outlined.Build
    Page.Tests -> Icons.Outlined.CheckCircle
    Page.History -> Icons.Outlined.History
    Page.Relations -> Icons.Outlined.AccountTree
    Page.Configs -> Icons.Outlined.PlayCircle
    Page.Preview -> Icons.Outlined.Language
    Page.GitHub -> Icons.Outlined.Source
    Page.Palette -> Icons.Outlined.Search
    Page.Problems -> Icons.Outlined.Warning
    Page.Snapshots -> Icons.Outlined.History
    Page.Rename -> Icons.Outlined.Edit
    Page.Assistant -> Icons.Outlined.Chat
}
@Composable fun Action(icon: ImageVector, name: String, click: () -> Unit) {
    IconButton(onClick=click, modifier=Modifier.size(42.dp)) { Icon(icon,name,Modifier.size(21.dp)) }
}
@Composable fun Strip(content: @Composable RowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal=6.dp),
        verticalAlignment=Alignment.CenterVertically, content=content)
}
@Composable fun Label(text: String) {
    Text(text.uppercase(), Modifier.padding(vertical=10.dp,horizontal=4.dp), color=colors.onSurfaceVariant,
        fontSize=11.sp, fontWeight=FontWeight.SemiBold, letterSpacing=1.3.sp)
}
@Composable fun Hint(text: String, modifier: Modifier=Modifier) {
    Text(text,modifier,color=colors.onSurfaceVariant,fontSize=12.sp,lineHeight=17.sp)
}
@Composable fun Tile(icon: ImageVector, title: String, subtitle: String="", modifier: Modifier=Modifier,
                     onClick: () -> Unit) {
    Row(modifier.fillMaxWidth().clickable(onClick=onClick).padding(13.dp),
        verticalAlignment=Alignment.CenterVertically, horizontalArrangement=Arrangement.spacedBy(12.dp)) {
        Icon(icon,null,tint=colors.primary, modifier=Modifier.size(22.dp))
        Column(Modifier.weight(1f)) {
            Text(title, fontSize=15.sp,fontWeight=FontWeight.Medium,maxLines=1,overflow=TextOverflow.Ellipsis)
            if(subtitle.isNotEmpty()) Hint(subtitle)
        }
        Icon(Icons.Outlined.ChevronRight,null,tint=colors.onSurfaceVariant,modifier=Modifier.size(18.dp))
    }
}
@Composable fun Block(content: @Composable ColumnScope.() -> Unit) {
    Surface(Modifier.fillMaxWidth(),RoundedCornerShape(14.dp),color=colors.surface,
        border=BorderStroke(1.dp,colors.outline.copy(alpha=.35f))) { Column(content=content) }
}
@Composable fun ScrollPage(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement=Arrangement.spacedBy(8.dp),content=content)
}
@Composable fun Field(value:String, title:String, modifier:Modifier=Modifier.fillMaxWidth(), change:(String)->Unit) {
    OutlinedTextField(value,change,modifier,label={Text(title)},singleLine=true,shape=RoundedCornerShape(10.dp))
}
@Composable private fun Connection() {
    val cm = LocalContext.current.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    fun online() = cm.getNetworkCapabilities(cm.activeNetwork)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)==true
    var network by remember { mutableStateOf(online()) }
    DisposableEffect(cm) {
        val callback = object: ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(n:Network,c:NetworkCapabilities) { network=online() }
            override fun onLost(n:Network) { network=online() }
        }
        cm.registerDefaultNetworkCallback(callback)
        onDispose { cm.unregisterNetworkCallback(callback) }
    }
    Text(if(network) "●  Online" else "●  Offline",color=if(network) colors.secondary else colors.onSurfaceVariant,
        fontSize=12.sp,modifier=Modifier.padding(8.dp))
}
@Composable fun Workspace(s:Studio) {
    MaterialTheme(colorScheme=if(s.dark) night else day) {
        val drawer=rememberDrawerState(DrawerValue.Closed)
        val scope=rememberCoroutineScope()
        val wide=LocalConfiguration.current.screenWidthDp>=740
        val snack=remember { SnackbarHostState() }
        val primary=Page.entries.take(5)
        val keyboard=WindowInsets.ime.getBottom(androidx.compose.ui.platform.LocalDensity.current)>0
        LaunchedEffect(s.message) {
            if(s.message.isNotEmpty()) { snack.showSnackbar(s.message); s.message="" }
        }
        BackHandler(s.page!=Page.Home && !drawer.isOpen) {
            when {
                s.page==Page.Editor && s.panel -> s.panel=false
                s.page==Page.Files && s.folder!=s.root -> s.folder=s.folder.parentFile!!
                else -> s.page=Page.Home
            }
        }
        ModalNavigationDrawer(drawerState=drawer,gesturesEnabled=drawer.isOpen,drawerContent={
            ModalDrawerSheet(Modifier.width(290.dp)) {
                Column(Modifier.verticalScroll(rememberScrollState()).padding(12.dp)) {
                    Row(Modifier.padding(14.dp),verticalAlignment=Alignment.CenterVertically) {
                        Image(androidx.compose.ui.res.painterResource(R.drawable.pyda_icon),null,Modifier.size(38.dp))
                        Spacer(Modifier.width(10.dp))
                        Text(androidx.compose.ui.res.stringResource(R.string.app_name),fontSize=24.sp,fontWeight=FontWeight.Bold)
                    }
                    Page.entries.forEach { p ->
                        NavigationDrawerItem({Text(p.label)},s.page==p,{
                            s.page=p; scope.launch { drawer.close() }
                        },icon={Icon(p.icon,null)})
                    }
                    Hint(s.runtime,Modifier.padding(14.dp))
                }
            }
        }) {
            Scaffold(snackbarHost={SnackbarHost(snack)}, modifier=Modifier.imePadding(),
                topBar={
                    Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal=6.dp,vertical=4.dp),
                        verticalAlignment=Alignment.CenterVertically) {
                        Action(Icons.Outlined.Menu,"Navigation"){scope.launch{drawer.open()}}
                        Column(Modifier.weight(1f)) {
                            Text(if(s.page==Page.Home)androidx.compose.ui.res.stringResource(R.string.app_name) else s.page.label,fontSize=19.sp,
                                fontWeight=FontWeight.Bold,maxLines=1)
                            Text(s.root.name,color=colors.onSurfaceVariant,fontSize=12.sp,maxLines=1)
                        }
                        Action(Icons.Outlined.Settings,"Settings"){s.page=Page.Settings}
                        Action(Icons.Outlined.Search,"Command palette"){s.page=Page.Palette}
                    }
                },bottomBar={
                    if(!wide && !keyboard) NavigationBar(containerColor=colors.surface) {
                        primary.forEach { p -> NavigationBarItem(s.page==p,{s.page=p},
                            {Icon(p.icon,null)}, label={Text(p.name,fontSize=11.sp,maxLines=1)}) }
                    }
                }) { pad ->
                Row(Modifier.padding(pad).fillMaxSize()) {
                    if(wide) NavigationRail(Modifier.verticalScroll(rememberScrollState())) {
                        Page.entries.forEach { p -> NavigationRailItem(s.page==p,{s.page=p},{Icon(p.icon,p.label)}) }
                    }
                    Column(Modifier.weight(1f)) {
                        s.updateTag?.let { tag ->
                            Surface(color=colors.secondaryContainer) {
                                Column(Modifier.fillMaxWidth().padding(horizontal=16.dp, vertical=6.dp)) {
                                    Text("PyDa ${tag.removePrefix("v")} is available", fontWeight=FontWeight.Bold)
                                    Row {
                                        TextButton({s.guard {
                                            s.app.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW,
                                                android.net.Uri.parse(RELEASE_PAGE)).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
                                        }}) { Text("View release") }
                                        TextButton(s::deferUpdate) { Text("Remind me later") }
                                    }
                                }
                            }
                        }
                        Crossfade(s.page,label="Section") { page ->
                            when(page) {
                                Page.Home -> Dashboard(s)
                                Page.Files -> Explorer(s)
                                Page.Editor -> Editor(s)
                                Page.Terminal -> TerminalView(s)
                                Page.Data -> DatabaseView(s)
                                Page.Settings -> Settings(s)
                                Page.Packages -> Packages(s)
                                Page.Cloud -> Cloud(s)
                                Page.Tools -> Utilities(s)
                                Page.Tests -> TestPanel(s)
                                Page.History -> HistoryPanel(s)
                                Page.Relations -> RelationshipPanel(s)
                                Page.Configs -> ConfigPanel(s)
                                Page.Preview -> PreviewPanel(s)
                                Page.GitHub -> GitHubPanel(s)
                                Page.Palette -> PalettePanel(s)
                                Page.Problems -> ProblemsPanel(s)
                                Page.Snapshots -> SnapshotPanel(s)
                                Page.Rename -> RenamePanel(s)
                                Page.Assistant -> AssistantPanel(s)
                            }
                        }
                    }
                }
            }
        }
        if(s.welcome) Welcome(s)
        s.prompt?.let { prompt ->
            var input by remember(prompt){mutableStateOf(prompt.initial.orEmpty())}
            AlertDialog(onDismissRequest={s.prompt=null}, title={Text(prompt.title)},
                text=if(prompt.initial!=null) {{ OutlinedTextField(input,{input=it},Modifier.fillMaxWidth()) }} else null,
                confirmButton={ TextButton({s.prompt=null; s.guard{prompt.action(input)}}) {Text(if(prompt.initial==null)"Confirm" else "Apply")} },
                dismissButton={TextButton({s.prompt=null}){Text("Cancel")}})
        }
    }
}

@Composable fun Dashboard(s:Studio) {
    var bytes by remember { mutableLongStateOf(0L) }
    var databases by remember { mutableIntStateOf(0) }
    LaunchedEffect(s.revision,s.root) {
        val root=s.root
        val result=withContext(Dispatchers.IO){root.scan().toList().let{ files->files.sumOf{it.length()} to files.count{it.isDb()} }}
        bytes=result.first; databases=result.second
    }
    val create=rememberProjectCreator(s)
    val open=rememberImport(s)
    LazyColumn(Modifier.fillMaxSize(),contentPadding=PaddingValues(16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
        item {
            Surface(shape=RoundedCornerShape(18.dp),color=colors.secondaryContainer) {
                Column(Modifier.fillMaxWidth().padding(18.dp),verticalArrangement=Arrangement.spacedBy(9.dp)) {
                    Text("CURRENT PROJECT",fontSize=11.sp,letterSpacing=1.5.sp,color=colors.onSecondaryContainer)
                    Text(s.root.name,fontWeight=FontWeight.Bold,fontSize=25.sp,maxLines=1)
                    Text(s.projectRuntime,fontSize=13.sp,fontFamily=mono)
                    Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                        Button({ (s.active?.file ?: s.root.resolve("main.py").takeIf{it.exists()})?.let{s.open(it)}
                            ?: run {s.page=Page.Files} }) { Text(if(s.active==null)"Open workspace" else "Resume editing") }
                        OutlinedButton({s.page=Page.Files}){ Text("Files") }
                    }
                }
            }
        }
        item {
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                listOf(Triple("${s.sessions.count{it.busy}} / ${s.sessions.size}","Running",Page.Terminal),
                    Triple("$databases","Databases",Page.Data),
                    Triple(android.text.format.Formatter.formatShortFileSize(s.app,bytes),"Source size",Page.Files)).forEach { (num,label,p) ->
                    Surface(Modifier.weight(1f).clickable{s.page=p},RoundedCornerShape(12.dp),color=colors.surfaceVariant){
                        Column(Modifier.padding(12.dp)){Text(num,fontWeight=FontWeight.Bold,fontSize=17.sp); Hint(label)}
                    }
                }
            }
        }
        item { Label("Quick actions")
            Block {
                val actions=listOf(Triple(Icons.Outlined.CreateNewFolder,"New project",create),
                    Triple(Icons.Outlined.FolderOpen,"Import folder",open),
                    Triple(Icons.Outlined.NoteAdd,"New file",{s.newFile(s.root)}),
                    Triple(Page.Terminal.icon,"Terminal",{s.page=Page.Terminal}),
                    Triple(Page.Data.icon,"SQLite",{s.page=Page.Data}),
                    Triple(Page.Packages.icon,"Packages",{s.page=Page.Packages}))
                actions.chunked(2).forEach { group -> Row {
                    group.forEach { (icon,title,fn)->Row(Modifier.weight(1f).clickable{fn()}.padding(14.dp),
                        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(9.dp)){
                        Icon(icon,null,tint=colors.primary,modifier=Modifier.size(20.dp)); Text(title,fontSize=14.sp)
                    } }
                } }
            }
        }
        if(s.recent.isNotEmpty()) {
            item{Label("Recent files")}
            items(s.recent.filter { it.exists() }.take(5)){ file -> Block {
                Tile(Icons.Outlined.Description,file.name,file.relativeTo(s.store.base).path){s.open(file)}
            }}
        }
        item{Label("Recent projects")}
        items(s.store.base.entries().filter{it.isDirectory}.sortedByDescending{it.lastModified()}.take(6)){ f ->
            Block{Tile(Page.Files.icon,f.name){s.guard{s.select(f)}}}
        }
    }
}
