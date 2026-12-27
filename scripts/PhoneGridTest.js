// Run with node scripts/PhoneGridTest.js. DOM fixture, no real device access.
const fs=require("node:fs"),vm=require("node:vm"),assert=require("node:assert/strict");
const dir=__dirname+"/../app/src/main/assets/phone/";
function element(){
 return {children:[],style:{},classList:{toggle(){}},querySelector:element,
  addEventListener(){},setPointerCapture(){},setAttribute(k,v){this[k]=v;},
  append(child){this.children.push(child);},add(child){this.append(child);},
  replaceChildren(){this.children=[];},getBoundingClientRect(){return {left:0,top:0,width:400,height:120};}};
}
const html=fs.readFileSync(dir+"index.html","utf8");
const nodes=Object.fromEntries([...html.matchAll(/\bid="([^"]+)"/g)].map(m=>[m[1],element()]));
const context=vm.createContext({
 document:{getElementById:id=>nodes[id],querySelectorAll:()=>[],createElement:element},
 history:{replaceState(){}},location:{hash:"",pathname:"/"},URLSearchParams,clearInterval,
 Option:function(label,value){Object.assign(this,{label,value});}
});
vm.runInContext(fs.readFileSync(dir+"app.js","utf8"),context);
const tick=()=>new Promise(resolve=>setImmediate(resolve));
const messages=[];
let rev=0;
context.mock=async(path,data)=>{
 assert.equal(path,"/api/layout");
 messages.push(data);
 if(data.endsWith(" cancel"))return "done";
 return ++rev+",5,8,2,1\nweather,0,Погода\nrates,10,Курсы\n+weather,1,Погода\n@weatherFormat,Сейчас\n@symbols,USD EUR,USD EUR BTC\n@ratesFormat,Таблица\n@dockSize,100%";
};
vm.runInContext("request=mock;alive=true",context);
(async()=>{
 nodes.openGrid.onclick();await tick();
 assert.equal(nodes.gridEditor.hidden,false);
 assert.equal(nodes.cells.children.length,2);
 assert.equal(nodes.shapes.children.length,5);
 assert.equal(nodes.gridSlots.children.length,4);
 assert.equal(nodes.selectedOptions.children[0].textContent,"Формат · Сейчас");
 let card=nodes.cells.children[0];
 const point=(x,y)=>({clientX:x,clientY:y,isPrimary:true,pointerId:1});
 card.onpointerdown(point(30,20));card.onpointermove(point(130,80));card.onpointerup(point(130,80));
 await tick();assert.equal(messages.at(-1),"1 weather:5");
 nodes.shapes.children[4].onclick();await tick();
 assert.equal(messages.at(-1),"2 weather:32");
 nodes.cells.children[1].onclick();
 assert.equal(nodes.selectedOptions.children[0].textContent,"Формат · Таблица");
 nodes.selectedOptions.children[0].onclick();await tick();
 assert.equal(messages.at(-1),"3 ratesFormat");
 nodes.selectedOptions.children[1].children[1].children[1].onclick();await tick();
 assert.equal(messages.at(-1),"4 rate:EUR:0");
 nodes.clockHint.onpointerdown(point(200,20));nodes.clockHint.onpointerup(point(380,105));await tick();
 assert.equal(messages.at(-1),"5 clock:10:2");
 nodes.cancelGrid.onclick();await tick();
 assert.equal(messages.at(-1),"6 cancel");assert.equal(nodes.gridEditor.hidden,true);
 console.log("Phone grid DOM fixture passed");
})().catch(error=>{console.error(error);process.exitCode=1;});
