"use strict";
const $=id=>document.getElementById(id);
let token=null, pairToken=null, chosen=null, previewUrl=null, alive=false, busy=false, pairingBusy=false, statusTimer=null, pairTimer=null, lastStatus=null, remoteBusy=false;
const fragment=new URLSearchParams(location.hash.slice(1));
if(fragment.has("p"))pairToken=fragment.get("p");
history.replaceState(null,"",location.pathname);
function status(label,good=false){$("status").classList.toggle("ready",good);$("status").querySelector("span").textContent=label;}
function end(message){alive=false;token=null;pairToken=null;clearInterval(statusTimer);clearInterval(pairTimer);$("connected").hidden=true;$("pairing").hidden=false;$("spinner").hidden=true;$("pairMessage").textContent=message;status("Нет связи");}
async function request(path,data="",type="text/plain;charset=UTF-8",secret=token) {
 if(!secret)throw Error("Сеанс не найден");
 const response=await fetch(path,{method:"POST",headers:{"Authorization":"Bearer "+secret,"Content-Type":type},body:data,cache:"no-store",credentials:"omit",redirect:"error",referrerPolicy:"no-referrer"});
 if(!response.ok){if(response.status===403){end("Сеанс завершён. Откройте QR на телевизоре ещё раз.");throw Error("Сеанс завершён");}
 if(response.status===409)throw Error("Вернитесь на главный экран UNVRSL TV.");if(response.status===429)throw Error("Подождите немного.");if(response.status===413)throw Error("Файл слишком большой.");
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
