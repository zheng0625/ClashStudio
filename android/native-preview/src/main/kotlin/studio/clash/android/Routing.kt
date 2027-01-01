package studio.clash.android

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import org.json.JSONObject

private val shapes=listOf("route","code","video","home","globe","send","bolt","shield")
private val kinds=linkedMapOf("DOMAIN" to "精确域名","DOMAIN-SUFFIX" to "域名后缀","IP-CIDR" to "IPv4 网段",
    "IP-CIDR6" to "IPv6 网段","PROCESS-NAME" to "应用包名")

@Composable internal fun Routing(m:StudioModel,route:Screen){
    val w=m.work
    val motion=LocalMotionEnabled.current
    val list=w.modules
    val index=route.id.toIntOrNull()?:-1
    val current=list.getOrNull(index)
    var sheet by remember{mutableStateOf("")}
    var edit by remember{mutableIntStateOf(-1)}
    var moving by remember{mutableStateOf(false)}
    var filter by remember{mutableStateOf("全部")}
    fun save(i:Int,value:RouteModule){
        val next=list.toMutableList()
        if(i==-1)next.add(value) else next[i]=value
        m.saveModules(next);sheet=""
    }
    fun show(which:String,i:Int){sheet=which;edit=i}
    fun replaceRules(next:List<Match>){save(index,current!!.copy(rules=next))}
    if(w.profile==null){Button({m.navigate(2)}){Text("先添加订阅")};return}
    var section by androidx.compose.runtime.saveable.rememberSaveable(index){mutableIntStateOf(0)}
    LazyColumn(contentPadding=if(current==null)bottomSpace else PaddingValues(bottom=32.dp),verticalArrangement=gap){
        if(current==null){
            item{
                Panel(selected=true){
                    Row(verticalAlignment=Alignment.CenterVertically){
                        Column(Modifier.weight(1f)){
                            Hint("当前订阅");Title(w.profile!!.getString("title"))
                        }
                        Button({show("新建模块",-1)}){Text("＋ 新建模块")}
                    }
                    Line("route","分流预演","按应用和域名查看匹配路径",{m.navigate(3,"分流预演")})
                    Hint("已开启 ${list.count{it.enabled}} / ${list.size} 个模块 · 按顺序优先匹配")
                }
            }
            item{
                Row(verticalAlignment=Alignment.CenterVertically){
                    Box(Modifier.weight(1f)){Title("分流模块")}
                    TextButton({moving=!moving}){Text(if(moving)"完成" else "调整顺序")}
                }
                if(list.isEmpty())Hint("创建模块，为域名、网段或应用指定统一出口。")
                if(m.mode!="rule")Hint("切换到规则模式后使用分流规则。")
            }
            itemsIndexed(list,key={_,v->v.title}){i,v->
                Panel(if(motion)Modifier.animateItem() else Modifier){
                    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=gap){
                        val tint=brandColors[v.hue]
                        Box(Modifier.size(39.dp).background(tint.copy(.14f),RoundedCornerShape(13.dp)),contentAlignment=Alignment.Center){Symbol(shapes[v.symbol],tint)}
                        Column(Modifier.weight(1f).pressFeedback{m.navigate(3,"模块详情",i.toString())}){
                            Title(v.title);Hint("${v.rules.size} 条规则")
                        }
                        if(moving){
                            for(d in listOf(-1,1))if(i+d in list.indices)Tool(if(d<0)"up" else "down","调整位置"){
                                m.saveModules(list.toMutableList().apply{add(i+d,removeAt(i))})
                            }
                        }else Switch(v.enabled,{save(i,v.copy(enabled=it))})
                    }
                    HorizontalDivider()
                    Row(Modifier.fillMaxWidth().pressFeedback{show("模块出口",i)}.heightIn(min=36.dp),verticalAlignment=Alignment.CenterVertically){
                        Box(Modifier.weight(1f)){Text(v.target,color=if(v.target in w.targets)blue else colors.error,maxLines=1,overflow=TextOverflow.Ellipsis)}
                        Hint("切换出口");Symbol("right",muted)
                    }
                }
            }
        }else{
            item{
                SummaryCard(shapes[current.symbol],if(current.enabled)"模块已开" else "已暂停",current.title,
                    "${current.rules.count{it.enabled}} 条规则启用 · ${current.target}")
            }
            item{
                Segments(listOf("自定义规则","模块设置"),{section=it}){page->
                    if(page==0) Hint("规则按顺序匹配，统一使用模块出口。") else Panel{
                    Line(shapes[current.symbol],current.title,"点击编辑模块",{show("编辑模块",index)}){
                        Switch(current.enabled,{save(index,current.copy(enabled=it))})
                    }
                    Line("route","模块出口",current.target,{show("模块出口",index)})
                    }
                }
            }
            if(section==0){
            item{Panel{Line("dock","选择应用","生成包名规则 · 共 ${current.packages().size} 项",{m.navigate(3,"选择应用",index.toString())})}}
            item{
                Row(verticalAlignment=Alignment.CenterVertically){
                    Box(Modifier.weight(1f)){Title("自定义规则 · ${current.rules.size}")}
                    TextButton({show("添加规则",-1)}){Text("＋ 添加规则")}
                }
                Options(listOf("全部","域名","网段","应用"),filter){filter=it}
            }
            val visible=current.rules.withIndex().filter{filter=="全部"||kinds[it.value.kind].orEmpty().contains(filter)}
            if(visible.isEmpty())item{Hint("暂无规则，点击添加规则。")}
            items(visible){(i,r)->
                Panel(click={show("编辑规则",i)}){
                    Row(verticalAlignment=Alignment.CenterVertically){
                        Column(Modifier.weight(1f)){Hint(kinds[r.kind].orEmpty());Title(r.value,16)}
                        Switch(r.enabled,{on->replaceRules(current.rules.toMutableList().apply{set(i,r.copy(enabled=on))})})
                    }
                }
            }
        }
        }
    }
    if(sheet.isEmpty())return
    val old=list.getOrNull(edit)
    Sheet(sheet,{sheet=""}){
        when(sheet){
            "模块出口"->{
                var q by remember{mutableStateOf("")}
                OutlinedTextField(q,{q=it},label={Text("搜索出口")},singleLine=true)
                val found=w.targets.filter{it.contains(q,true)}
                found.take(40).forEach{t->Line(if(old!!.target==t)"check" else "route",t,click={save(edit,old.copy(target=t))})}
                if(found.size>40)Hint("输入关键词查看更多出口")
            }
            "新建模块","编辑模块"->{
                var title by remember{mutableStateOf(old?.title.orEmpty())}
                var symbol by remember{mutableIntStateOf(old?.symbol?:0)}
                var hue by remember{mutableIntStateOf(old?.hue?:0)}
                var target by remember{mutableStateOf(old?.target?:w.targets.getOrNull(2)?:"DIRECT")}
                OutlinedTextField(title,{title=it.take(40)},label={Text("模块名称")},singleLine=true)
                Hint("图标与颜色")
                Row(Modifier.horizontalScroll(rememberScrollState())){
                    shapes.forEachIndexed{i,name->IconButton({symbol=i}){Symbol(name,if(i==symbol)blue else muted)}}
                }
                Row{brandColors.forEachIndexed{i,c->IconButton({hue=i}){Box(Modifier.size(27.dp).background(c,CircleShape),contentAlignment=Alignment.Center){if(hue==i)Symbol("check",Color.White)}}}}
                Hint("模块出口 · 保存后可在列表中搜索切换")
                Options(w.targets.take(24),target){target=it}
                Button({save(edit,RouteModule(title.trim(),target,old?.enabled?:true,symbol,hue,old?.rules.orEmpty()))},
                    enabled=title.isNotBlank()&&list.withIndex().none{it.index!=edit&&it.value.title==title.trim()}){Text("保存模块")}
                if(old!=null)TextButton({sheet="删除模块"}){Text("删除模块",color=colors.error)}
            }
            "删除模块"->{
                Text("将删除模块及其全部规则。")
                Button({m.saveModules(list.filterIndexed{i,_->i!=index});m.navigate(3)}){Text("确认删除")}
            }
            "删除规则"->Button({replaceRules(current!!.rules.filterIndexed{i,_->i!=edit})}){Text("确认删除规则")}
            else->{
                val r=current!!.rules.getOrNull(edit)
                var kind by remember{mutableStateOf(r?.kind?:"DOMAIN")}
                var value by remember{mutableStateOf(r?.value.orEmpty())}
                Options(kinds.values.toList(),kinds[kind]!!){s->kind=kinds.entries.first{it.value==s}.key}
                OutlinedTextField(value,{value=it.take(253)},label={Text(kinds[kind]!!)},singleLine=true)
                Hint("继承模块出口 · "+current.target)
                if(kind==PACKAGE_RULE){
                    if(!w.policy.admits(value.trim()))Hint("该应用绕过 VPN，手动保存不会改变 VPN 范围。",colors.error)
                    if(list.filterIndexed{i,_->i!=index}.any{value.trim() in it.packages()})Hint("其他模块已匹配此包名，将按模块顺序生效。")
                }
                Button({
                    val next=current.rules.toMutableList()
                    val match=Match(kind,value.trim(),r?.enabled?:true)
                    if(edit<0)next.add(match) else next[edit]=match
                    filter="全部";replaceRules(next)
                },enabled=value.isNotBlank()){Text("保存规则")}
                if(r!=null)TextButton({sheet="删除规则"}){Text("删除规则",color=colors.error)}
            }
        }
    }
}
