package dev.pystudio

import android.content.Context
import android.graphics.*
import android.text.*
import android.text.style.BackgroundColorSpan
import android.text.style.ForegroundColorSpan
import android.view.*
import android.widget.EditText

fun indentation(before:String, unit:String):String {
    val line=before.substringAfterLast('\n')
    val leading=line.takeWhile{it==' ' || it=='\t'}
    val body=line.substringBefore('#').trimEnd()
    return when {
        body.lastOrNull() in listOf(':','(','[','{') -> leading+unit
        body.trimStart().substringBefore(' ') in listOf("return","pass","break","continue","raise") -> leading.removeSuffix(unit)
        else -> leading
    }
}
private val pyTokens=Regex("""#[^\n]*|"(?:\\.|[^"\\\n])*"|'(?:\\.|[^'\\\n])*'|\b(?:and|as|assert|async|await|break|case|class|continue|def|del|elif|else|except|False|finally|for|from|global|if|import|in|is|lambda|match|None|nonlocal|not|or|pass|raise|return|True|try|while|with|yield)\b|\b\d+(?:\.\d+)?\b|\b\w+(?=\()""")
private val sqlTokens=Regex("""--[^\n]*|'[^']*'|"[^"]*"|\b(?:select|from|where|and|or|insert|create|into|values|update|set|join|on|as|group|limit|order|by|alter|drop|table|delete|index|primary|key|integer|text|null|not|distinct|asc|desc|having|count|sum|avg|pragma|default)\b|\b\d+\b""",RegexOption.IGNORE_CASE)

@Suppress("AppCompatCustomView")
class CodeView(context: Context,val sql:Boolean=false): EditText(context) {
    var unit="    "
    var edited:(String)->Unit={}
    var selected:(Int)->Unit={}
    var save:()->Unit={}
    var runScript:()->Unit={}
    var dark=true
    var errorLine=0
    var points=listOf<Int>()
    private val gutter=Paint(Paint.ANTI_ALIAS_FLAG).apply{ typeface=Typeface.MONOSPACE;textAlign=Paint.Align.RIGHT }
    private val density=resources.displayMetrics.density
    private val pad=(48*density).toInt()
    private var internal=false
    private var added=""
    private var position=0
    private var enabledHighlight=false
    private val update=Runnable{ highlight() }
    private val pairs=mapOf('(' to ')','[' to ']','{' to '}', '\'' to '\'', '"' to '"')
    init {
        background=null
        gravity=Gravity.TOP or Gravity.START
        inputType=InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or
            InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
        typeface=Typeface.MONOSPACE
        setPadding(pad,(10*density).toInt(),12,36)
        setLineSpacing(3*density,1f)
        isVerticalScrollBarEnabled=true
        isHorizontalScrollBarEnabled=true
        enabledHighlight=true
        addTextChangedListener(object:TextWatcher {
            override fun beforeTextChanged(s:CharSequence?,start:Int,count:Int,after:Int) {}
            override fun onTextChanged(s:CharSequence,start:Int,before:Int,count:Int) {
                if(internal)return
                added=if(count==1 && before==0)s[start].toString() else ""
                position=start+count
            }
            override fun afterTextChanged(e:Editable) {
                if(internal)return
                internal=true
                try {
                    val ch=added.singleOrNull()
                    val next=e.getOrNull(position)
                    if(ch=='\n' && !sql) {
                        val extra=indentation(e.substring(0,position-1),unit)
                        if(extra.isNotEmpty())e.insert(position,extra)
                    } else if(ch!=null && ch==next && ch in pairs.values) {
                        e.delete(position,position+1)
                    } else if(ch in pairs && (next==null || next.isWhitespace() || next in pairs.values)) {
                        e.insert(position,pairs[ch].toString());setSelection(position)
                    }
                } finally {internal=false}
                edited(e.toString())
                selected(selectionStart.coerceAtLeast(0))
                schedule()
            }
        })
    }
    override fun onSelectionChanged(start:Int,end:Int) {
        super.onSelectionChanged(start,end)
        if(enabledHighlight && !internal && start>=0){selected(start);schedule()}
    }
    override fun onKeyDown(key:Int,event:KeyEvent):Boolean {
        when {
            key==KeyEvent.KEYCODE_TAB -> insert(unit)
            event.isCtrlPressed && key==KeyEvent.KEYCODE_S -> save()
            key==KeyEvent.KEYCODE_F5 -> runScript()
            else -> return super.onKeyDown(key,event)
        }
        return true
    }
    fun insert(value:String) {
        val a=selectionStart.coerceAtLeast(0)
        val b=selectionEnd.coerceAtLeast(0)
        text.replace(minOf(a,b),maxOf(a,b),value)
    }
    fun load(value:String,caret:Int=selectionStart) {
        internal=true
        setText(value)
        setSelection(caret.coerceIn(0,value.length))
        internal=false
        schedule()
    }
    fun schedule(){removeCallbacks(update);postDelayed(update,90)}
    private fun highlight() {
        val e=text
        e.getSpans(0,e.length,ForegroundColorSpan::class.java).forEach(e::removeSpan)
        e.getSpans(0,e.length,BackgroundColorSpan::class.java).forEach(e::removeSpan)
        val source=e.toString()
        val palette=if(dark) intArrayOf(0xff8498b1.toInt(),0xffeabe82.toInt(),0xff88dbb2.toInt(),0xff88c6ff.toInt(),0xffd4a3ff.toInt())
            else intArrayOf(0xff56717b.toInt(),0xff9c4413.toInt(),0xff007458.toInt(),0xff094db0.toInt(),0xff8126a1.toInt())
        if(source.length<120000) (if(sql)sqlTokens else pyTokens).findAll(source).take(5000).forEach { m->
            val i=when(m.value.first()){
                '#','-'->0
                '"','\''->1
                in '0'..'9'->2
                else->if(source.getOrNull(m.range.last+1)=='(')3 else 4
            }
            e.setSpan(ForegroundColorSpan(palette[i]),m.range.first,m.range.last+1,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        fun mark(a:Int,b:Int,color:Int){if(a>=0 && b>a && b<=e.length)e.setSpan(BackgroundColorSpan(color),a,b,33)}
        if(errorLine>0) {
            val start=source.lineSequence().take(errorLine-1).sumOf{it.length+1}
            mark(start,source.indexOf('\n',start).let{if(it<0)e.length else it},0x44fc5252)
        }
        val a=selectionStart-1
        val c=source.getOrNull(a)?:return
        if(c !in "()[]{}")return
        val direction=if(c in pairs)1 else -1
        val match=pairs[c]?:pairs.entries.first{it.value==c}.key
        var depth=1
        var j=a+direction
        while(j in source.indices) {
            if(source[j]==c)depth++ else if(source[j]==match)depth--
            if(depth==0){mark(a,a+1,0x5580bfff);mark(j,j+1,0x5580bfff);break}
            j+=direction
        }
    }
    override fun onDraw(canvas:Canvas) {
        super.onDraw(canvas)
        val l=layout?:return
        gutter.textSize=textSize*.79f
        gutter.color=if(dark)0xff121a26.toInt() else 0xfff0f5fa.toInt()
        canvas.drawRect(scrollX.toFloat(),scrollY.toFloat(),scrollX+pad-6*density,(scrollY+height).toFloat(),gutter)
        val first=l.getLineForVertical(scrollY)
        val last=l.getLineForVertical(scrollY+height)
        var n=1
        for(i in 0 until l.getLineStart(first))if(text[i]=='\n')n++
        for(i in first..last) {
            val index=l.getLineStart(i)
            if(index>0 && text[index-1]!='\n')continue
            gutter.color=if(n==errorLine || n in points)0xfff16a71.toInt() else 0xff8195ab.toInt()
            canvas.drawText(n.toString(),scrollX+pad-12*density,(l.getLineBaseline(i)+paddingTop).toFloat(),gutter)
            n++
        }
    }
}
