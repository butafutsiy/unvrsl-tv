"use strict";
const $=id=>document.getElementById(id);
let token=null, pairToken=null, chosen=null, previewUrl=null, alive=false, busy=false, pairingBusy=false, statusTimer=null, pairTimer=null, lastStatus=null, remoteBusy=false;
let catalogue=null, draft=null, drag=null;
const fragment=new URLSearchParams(location.hash.slice(1));
if(fragment.has("p"))pairToken=fragment.get("p");
history.replaceState(null,"",location.pathname);
function status(label,good=false){$("status").classList.toggle("ready",good);$("status").querySelector("span").textContent=label;}
function end(message){alive=false;token=null;pairToken=null;catalogue=null;draft=null;drag=null;clearInterval(statusTimer);clearInterval(pairTimer);$("connected").hidden=true;$("pairing").hidden=false;$("spinner").hidden=true;$("pairMessage").textContent=message;status("Нет связи");}
async function request(path,data="",type="text/plain;charset=UTF-8",secret=token) {
 if(!secret)throw Error("Сеанс не найден");
 const response=await fetch(path,{method:"POST",headers:{"Authorization":"Bearer "+secret,"Content-Type":type},body:data,cache:"no-store",credentials:"omit",redirect:"error",referrerPolicy:"no-referrer"});
 if(!response.ok){if(response.status===403){end("Сеанс завершён. Откройте QR на телевизоре ещё раз.");throw Error("Сеанс завершён");}
 if(response.status===409)throw Error("Вернитесь на главный экран UNVRSL TV.");if(response.status===412)throw Error("Список изменился на телевизоре. Обновите список перед сохранением.");if(response.status===503)throw Error("Не удалось получить актуальный список TV.");if(response.status===429)throw Error("Подождите немного.");if(response.status===413)throw Error("Файл слишком большой.");
 throw Error("Действие не выполнено. Проверьте формат и повторите.");}
 return response.text();
}
async function pollPair(){
 if(!pairToken||pairingBusy)return;pairingBusy=true;
 try{const answer=await request("/api/pair","","text/plain;charset=UTF-8",pairToken);
 if(answer==="pending")return;
 if(!/^[A-Za-z0-9_-]{32}$/.test(answer))throw Error("Неверный ответ");
 token=answer;pairToken=null;clearInterval(pairTimer);alive=true;$("connected").hidden=false;$("pairing").hidden=true;status("Подключено",true);pollStatus();statusTimer=setInterval(pollStatus,5000);
 }catch(e){if(pairToken)end("Не удалось подключиться. Сканируйте новый QR на телевизоре.");}finally{pairingBusy=false;}
}
async function pollStatus(){
 if(!alive||busy)return;
 try{const answer=await request("/api/status");lastStatus=answer;status(answer==="ready"?"Подключено":"Ожидание TV",answer==="ready");}
 catch(e){if(alive){status("Нет связи");lastStatus=null;}}
}
function notice(text){$("notice").textContent=text;}
async function act(fn){if(!alive||busy)return;busy=true;try{await fn();}catch(e){notice(e.message||"Не удалось выполнить");}finally{busy=false;}}
document.querySelectorAll(".tab").forEach(button=>button.addEventListener("click",()=>{
 document.querySelectorAll(".tab").forEach(b=>b.classList.toggle("selected",b===button));
 document.querySelectorAll(".panel").forEach(p=>p.hidden=p.id!==button.dataset.panel);notice("");
}));
document.querySelectorAll("[data-cmd]").forEach(button=>button.addEventListener("click",async()=>{
 if(!alive||busy||remoteBusy)return;
 if(button.dataset.cmd==="7"&&!confirm("Изменить избранное для выбранной на TV плитки? Если панель заполнена, новая плитка заменит последнюю."))return;remoteBusy=true;
 try{await request("/api/command",button.dataset.cmd);notice(button.dataset.cmd==="7"?"Команда избранного отправлена":"Команда отправлена");}
 catch(e){notice(e.message);}finally{remoteBusy=false;}
}));
// Authenticated snapshot; all drag/arrow edits are a browser-memory draft.
// Only the explicit Save sends a complete visible order + revision to Android.
function readCatalogue(text){
 const data=JSON.parse(text);
 if(!data||typeof data.revision!=="string"||!/^[0-9a-f]{16}-[0-9a-f]{16}$/.test(data.revision)
  ||!Number.isInteger(data.favoriteCount)||!Number.isInteger(data.maxFavorites)||data.maxFavorites<1||data.maxFavorites>6
  ||!Array.isArray(data.apps)||data.apps.length>256||data.favoriteCount<0||data.favoriteCount>data.maxFavorites||data.favoriteCount>data.apps.length)
  throw Error("Получен неверный список приложений.");
 const seen=new Set();
 const apps=data.apps.map(app=>{
  if(!app||typeof app.package!=="string"||app.package.length>255||!/^([A-Za-z][A-Za-z0-9_]*)(\.[A-Za-z][A-Za-z0-9_]*)*$/.test(app.package)
   ||typeof app.title!=="string"||app.title.length>200||seen.has(app.package))throw Error("Получен неверный список приложений.");
  seen.add(app.package);return {package:app.package,title:app.title||app.package};
 });
 return {revision:data.revision,favoriteCount:data.favoriteCount,maxFavorites:data.maxFavorites,apps};
}
function loadDraft(data){
 catalogue=data;
 draft={favorites:data.apps.slice(0,data.favoriteCount),others:data.apps.slice(data.favoriteCount)};
 $("catalogueEditor").hidden=false;
 $("loadCatalogue").textContent="Обновить список с TV";
 renderCatalogue();
}
function draftChanged(){
 if(!catalogue||!draft)return false;
 return draft.favorites.length!==catalogue.favoriteCount ||
  [...draft.favorites,...draft.others].some((app,i)=>app.package!==catalogue.apps[i].package);
}
function draftButtons(){
 const changed=draftChanged();
 $("saveCatalogue").disabled=!changed;
 $("resetCatalogueDraft").disabled=!changed;
 $("draftState").textContent=changed?"Есть несохранённые изменения":"Порядок не изменён.";
 $("draftState").classList.toggle("dirty",changed);
}
function moveApp(pkg,to,at){
 if(!draft||busy)return;
 const from=draft.favorites.some(a=>a.package===pkg)?"favorites":"others";
 const source=draft[from],target=draft[to];if(!source||!target)return;
 const index=source.findIndex(a=>a.package===pkg);if(index<0)return;
 if(from!=="favorites"&&to==="favorites"&&target.length>=catalogue.maxFavorites){
  notice("В избранном максимум "+catalogue.maxFavorites+" плиток. Сначала уберите одну.");return;
 }
 const [item]=source.splice(index,1);
 if(from===to&&index<at)at--;
 target.splice(Math.max(0,Math.min(target.length,at)),0,item);
 renderCatalogue();notice("");
}
function stepApp(pkg,group,delta){
 if(!draft||busy)return;
 const list=draft[group],index=list.findIndex(a=>a.package===pkg);
 if(index<0||index+delta<0||index+delta>=list.length)return;
 [list[index],list[index+delta]]=[list[index+delta],list[index]];
 renderCatalogue();notice("");
 // Keep keyboard/screen-reader focus on the same row after re-render.
 const row=[...document.querySelectorAll(".catalog-row")].find(r=>r.dataset.package===pkg);
 if(row){const btn=row.querySelector(delta<0?"[data-step='up']":"[data-step='down']");
  if(btn&&!btn.disabled)btn.focus();else row.querySelector(".grip").focus();}
}
function togglePinned(pkg,group){
 if(group==="favorites")moveApp(pkg,"others",0);
 else moveApp(pkg,"favorites",draft.favorites.length);
}
function clearDrop(){
 document.querySelectorAll(".drop-target,.drop-list,.dragging").forEach(el=>el.classList.remove("drop-target","drop-list","dragging"));
}
function dropAt(x,y){
 const node=document.elementFromPoint(x,y);
 const list=node?.closest(".catalog-list"),row=node?.closest(".catalog-row");
 if(!list||!draft)return null;
 const group=list.dataset.group;
 if(group!=="favorites"&&group!=="others")return null;
 let index=draft[group].length;
 if(row&&row.parentElement===list){
  index=draft[group].findIndex(app=>app.package===row.dataset.package);
  if(index<0)return null;
  if(y>row.getBoundingClientRect().top+row.getBoundingClientRect().height/2)index++;
 }
 return {group,index,list,row};
}
function dragHandle(button,pkg,row){
 button.addEventListener("pointerdown",e=>{
  if(!draft||busy||drag||e.button!==0)return;
  drag={id:e.pointerId,pkg,startX:e.clientX,startY:e.clientY,moved:false,target:null};
  button.setPointerCapture(e.pointerId);e.preventDefault();
 });
 button.addEventListener("pointermove",e=>{
  if(!drag||drag.id!==e.pointerId||drag.pkg!==pkg)return;
  if(!drag.moved&&Math.hypot(e.clientX-drag.startX,e.clientY-drag.startY)<6)return;
  drag.moved=true;clearDrop();row.classList.add("dragging");
  drag.target=dropAt(e.clientX,e.clientY);
  if(drag.target){drag.target.list.classList.add("drop-list");if(drag.target.row)drag.target.row.classList.add("drop-target");}
  if(e.clientY<90)window.scrollBy(0,-12);
  else if(e.clientY>window.innerHeight-90)window.scrollBy(0,12);
 });
 function finish(e,apply){
  if(!drag||drag.id!==e.pointerId||drag.pkg!==pkg)return;
  const target=drag.target,moved=drag.moved;drag=null;clearDrop();
  if(button.hasPointerCapture(e.pointerId))button.releasePointerCapture(e.pointerId);
  if(apply&&moved&&target)moveApp(pkg,target.group,target.index);
 }
 button.addEventListener("pointerup",e=>finish(e,true));
 button.addEventListener("pointercancel",e=>finish(e,false));
 button.addEventListener("lostpointercapture",e=>finish(e,false));
}
function catalogButton(text,label,cls,handler){
 const b=document.createElement("button");b.type="button";b.className="catalog-tool "+cls;
 b.textContent=text;b.setAttribute("aria-label",label);b.title=label;if(handler)b.addEventListener("click",handler);return b;
}
function renderGroup(group,id){
 const list=$(id);list.replaceChildren();
 const items=draft[group];
 if(!items.length){const empty=document.createElement("div");empty.className="catalog-empty";
  empty.textContent=group==="favorites"?"Добавьте плитку из каталога":"Нет других приложений";list.append(empty);return;}
 items.forEach((app,index)=>{
  const row=document.createElement("div");row.className="catalog-row";row.dataset.package=app.package;
  const grip=catalogButton("≡","Перетащить "+app.title,"grip");dragHandle(grip,app.package,row);
  const title=document.createElement("span");title.className="catalog-title";title.textContent=app.title;title.title=app.title;
  const up=catalogButton("↑","Переместить выше: "+app.title,"",()=>stepApp(app.package,group,-1));
  const down=catalogButton("↓","Переместить ниже: "+app.title,"",()=>stepApp(app.package,group,1));
  up.dataset.step="up";down.dataset.step="down";up.disabled=index===0;down.disabled=index===items.length-1;
  const pinned=group==="favorites",star=catalogButton(pinned?"★":"☆",(pinned?"Убрать из избранного: ":"В избранное: ")+app.title,"star"+(pinned?" pinned":""),()=>togglePinned(app.package,group));
  star.setAttribute("aria-pressed",String(pinned));
  row.append(grip,title,up,down,star);list.append(row);
 });
}
function renderCatalogue(){
 if(!draft||!catalogue)return;
 $("appCount").textContent=String(catalogue.apps.length);
 $("favoriteCount").textContent=draft.favorites.length+" / "+catalogue.maxFavorites;
 $("otherCount").textContent=String(draft.others.length);
 renderGroup("favorites","catalogFavorites");renderGroup("others","catalogOthers");draftButtons();
}
$("loadCatalogue").addEventListener("click",()=>act(async()=>{
 if(draftChanged()&&!confirm("Обновить список и отменить несохранённые изменения?"))return;
 loadDraft(readCatalogue(await request("/api/catalogue")));notice("Список загружен.");
}));
$("saveCatalogue").addEventListener("click",()=>act(async()=>{
 if(!draftChanged())return;
 $("saveCatalogue").disabled=true;
 const payload=[catalogue.revision,String(draft.favorites.length),...draft.favorites.map(a=>a.package),...draft.others.map(a=>a.package)].join("\n");
 try{loadDraft(readCatalogue(await request("/api/save-catalogue",payload)));notice("Порядок сохранён на телевизоре.");}
 finally{draftButtons();}
}));
$("resetCatalogueDraft").addEventListener("click",()=>{
 if(!busy&&catalogue){loadDraft(catalogue);notice("Изменения отменены.");}
});
$("file").addEventListener("change",()=>{
 const file=$("file").files[0];if(!file)return;
 if(!["image/jpeg","image/png","image/webp"].includes(file.type)||file.size>8*1024*1024){
  chosen=null;if(previewUrl){URL.revokeObjectURL(previewUrl);previewUrl=null;}$("photo").removeAttribute("src");$("photo").hidden=true;$("photoIcon").hidden=false;$("photoTip").hidden=false;$("applyWallpaper").disabled=true;
  notice("Выберите JPG, PNG или WebP до 8 МБ.");return;
 }
 if(previewUrl)URL.revokeObjectURL(previewUrl);
 chosen=file;previewUrl=URL.createObjectURL(file);$("photo").src=previewUrl;$("photo").hidden=false;$("photoIcon").hidden=true;$("photoTip").hidden=true;$("applyWallpaper").disabled=false;notice("Предпросмотр: обрезка 16:9");
});
$("applyWallpaper").addEventListener("click",()=>act(async()=>{
 if(!chosen)return;const b=$("applyWallpaper");b.disabled=true;notice("Загружаем фото…");
 try{await request("/api/wallpaper",chosen,chosen.type);notice("Обои установлены на телевизоре.");}finally{b.disabled=false;}
}));
$("resetWallpaper").addEventListener("click",()=>act(async()=>{
 if(!confirm("Вернуть обои, которые были до загрузки с телефона?"))return;
 await request("/api/reset-wallpaper");notice("Прежние обои восстановлены.");
}));
let avatarChosen=null,avatarUrl=null;
$("avatarFile").addEventListener("change",()=>{
 const file=$("avatarFile").files[0];
 if(avatarUrl)URL.revokeObjectURL(avatarUrl);
 avatarChosen=null;avatarUrl=null;$("avatarPhoto").removeAttribute("src");$("avatarPreview").hidden=true;$("applyAvatar").disabled=true;
 if(!file)return;
 if(!["image/jpeg","image/png","image/webp"].includes(file.type)||file.size>8*1024*1024){notice("Выберите JPG, PNG или WebP до 8 МБ.");return;}
 avatarChosen=file;avatarUrl=URL.createObjectURL(file);$("avatarPhoto").src=avatarUrl;$("avatarPreview").hidden=false;$("applyAvatar").disabled=false;
 notice("Предпросмотр аватара: обрезка по центру.");
});
$("applyAvatar").addEventListener("click",()=>act(async()=>{
 if(!avatarChosen)return;
 if(!confirm("Сохранить это фото профиля на телевизоре?"))return;
 const b=$("applyAvatar");b.disabled=true;
 try{await request("/api/avatar",avatarChosen,avatarChosen.type);notice("Аватар установлен на телевизоре.");}finally{b.disabled=false;}
}));
$("resetAvatar").addEventListener("click",()=>act(async()=>{
 if(!confirm("Удалить загруженное фото профиля с телевизора?"))return;
 await request("/api/reset-avatar");
 if(avatarUrl)URL.revokeObjectURL(avatarUrl);avatarUrl=null;avatarChosen=null;$("avatarFile").value="";
 $("avatarPhoto").removeAttribute("src");$("avatarPreview").hidden=true;$("applyAvatar").disabled=true;notice("Фото удалено с телевизора.");
}));
$("loadNote").addEventListener("click",()=>act(async()=>{
 $("note").value=await request("/api/note");$("noteEditor").hidden=false;notice("Заметка загружена.");
}));
$("saveNote").addEventListener("click",()=>act(async()=>{await request("/api/save-note",$("note").value);notice("Заметка сохранена.");}));
$("loadAppearance").addEventListener("click",()=>act(async()=>{
 const items=(await request("/api/appearance")).split(",");
 for(const item of items){const [key,value]=item.split("=");const field=document.getElementById(key);if(field&&field.dataset.appearance===key)field.checked=value==="1";}
 $("appearance").hidden=false;notice("");
}));
document.querySelectorAll("[data-appearance]").forEach(input=>input.addEventListener("change",()=>{
 const value=input.checked;if(busy){input.checked=!value;return;}
 act(async()=>{try{await request("/api/save-appearance",input.dataset.appearance+"="+(value?"1":"0"));notice("Настройка сохранена.");}
 catch(e){input.checked=!value;throw e;}});
}));
$("disconnect").addEventListener("click",()=>act(async()=>{await request("/api/close");end("Телефон отключён. Для нового подключения откройте QR на телевизоре.");}));
if(!pairToken||!/^[A-Za-z0-9_-]{32}$/.test(pairToken))end("Откройте настройки UNVRSL TV → Телефон и сканируйте QR-код.");
else{pollPair();pairTimer=setInterval(pollPair,2000);}
