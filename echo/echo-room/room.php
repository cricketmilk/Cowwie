<?php http_response_code(404); exit; /* asked for directly, this file is not here; the plugin and pocket/server.js send everything after this line */ ?>
<!doctype html>
<html lang="en">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1,viewport-fit=cover">
<meta name="robots" content="noindex,nofollow">
<meta name="theme-color" content="#050605">
<title>&middot;</title>
<style>
*{box-sizing:border-box;margin:0}
html,body{height:100%}
body{display:flex;flex-direction:column;height:100dvh;background:#050605;color:#d5ddd0;font:14px/1.55 ui-monospace,SFMono-Regular,Menlo,Consolas,"Liberation Mono",monospace;text-shadow:0 0 6px rgba(213,221,208,.35);overflow:hidden;-webkit-text-size-adjust:100%}
body:after{content:"";position:fixed;inset:0;pointer-events:none;background:repeating-linear-gradient(rgba(0,0,0,.22) 0 1px,transparent 1px 3px),radial-gradient(ellipse at center,transparent 55%,rgba(0,0,0,.6))}
header,form,footer{flex:none;padding:10px 14px;padding-left:max(14px,env(safe-area-inset-left));padding-right:max(14px,env(safe-area-inset-right))}
header{display:flex;justify-content:space-between;gap:12px;border-bottom:1px solid #2a2f29;letter-spacing:.12em}
h1{font:inherit;font-weight:700}
#here{color:#8a9386;white-space:nowrap}
main{flex:1;overflow-y:auto;padding:12px 14px;overflow-wrap:anywhere;animation:f 7s infinite}
main div{margin-bottom:5px}
.s{color:#8a9386}
.m i{font-style:normal;color:#6d756a}
.m b{font-weight:400;color:#8a9386}
.mine b{color:#fff}
form{display:flex;align-items:center;gap:8px;border-top:1px solid #2a2f29}
input{flex:1;min-width:0;background:none;border:0;outline:0;color:#fff;font:inherit;font-size:16px;caret-color:#fff;text-shadow:inherit}
input::placeholder{color:#555c53}
input:disabled{opacity:.4}
form:focus-within{border-top-color:#d5ddd0}
#n{color:#6d756a;font-size:12px}
footer{padding-top:0;padding-bottom:max(10px,env(safe-area-inset-bottom));color:#6d756a;font-size:12px;letter-spacing:.1em}
footer:after{content:"_";animation:b 1s steps(1) infinite}
@keyframes b{50%{opacity:0}}
@keyframes f{0%,96%,100%{opacity:1}97%{opacity:.86}98%{opacity:.97}}
.x:after{display:none}
@media(prefers-reduced-motion:reduce){main,footer:after{animation:none}}
</style>
</head>
<body>
<header><h1 id="tag">&middot;</h1><span id="here">-- ON FREQUENCY</span></header>
<main id="feed" aria-live="polite"></main>
<form id="f" autocomplete="off"><label for="m">&gt;</label><input id="m" maxlength="200" enterkeyhint="send" autocapitalize="off" autocorrect="off" spellcheck="false" placeholder="transmit" aria-label="Message"><span id="n">200</span></form>
<footer id="st" role="status">TUNING</footer>
<script>
(function(){
// FAST, where the site has one, is the same API without the cost of starting WordPress for every poll.
var API="/api/echo",FAST="",cur=FAST||API;
function $(i){return document.getElementById(i)}
var feed=$("feed"),inp=$("m"),st=$("st"),sid="",since=0,ttl=27e5,skew=0,fails=0,timer=0,you="",busy=0,hold=0,open=1,booted=0,dead=0,was=0,stir=Date.now();
try{sid=localStorage.getItem("echo")||""}catch(e){}
if(!/^[a-f0-9]{32}$/.test(sid)){
  sid="";var a=new Uint8Array(16);
  if(window.crypto&&crypto.getRandomValues)crypto.getRandomValues(a);else for(var i=0;i<16;i++)a[i]=Math.random()*256;
  for(i=0;i<16;i++)sid+=(a[i]<16?"0":"")+a[i].toString(16);
  try{localStorage.setItem("echo",sid)}catch(e){}
}
function two(n){return(n<10?"0":"")+n}
function near(){return feed.scrollHeight-feed.scrollTop-feed.clientHeight<60}
function put(el){var n=near();feed.appendChild(el);while(feed.children.length>90)feed.removeChild(feed.firstChild);if(n)feed.scrollTop=feed.scrollHeight}
function sys(t){var d=document.createElement("div");d.className="s";d.textContent="> "+t;put(d)}
function say(t,ms){st.textContent=t;hold=Date.now()+(ms||0)}
function add(m){
  if(m.id>since)since=m.id;
  var d=document.createElement("div"),t=new Date(m.t-skew),i=document.createElement("i"),b=document.createElement("b");
  d.className=m.h===you?"m mine":"m";d.setAttribute("data-t",m.t);
  i.textContent=two(t.getHours())+":"+two(t.getMinutes())+" ";b.textContent=m.h+" ";
  d.appendChild(i);d.appendChild(b);d.appendChild(document.createTextNode(m.m));put(d)
}
function decay(){
  var now=Date.now()+skew,l=feed.querySelectorAll(".m");
  for(var i=0;i<l.length;i++){var a=(now-l[i].getAttribute("data-t"))/ttl;if(a>=1)feed.removeChild(l[i]);else l[i].style.opacity=1-.7*a*a}
}
function boot(d){
  booted=1;
  var L=["CARRIER DETECTED"];if(d.note)L.push(d.note);
  L.push("MESSAGES DECAY AFTER "+Math.round(d.ttl/6e4)+" MIN. NOTHING IS ARCHIVED.","STRANGERS ARE LISTENING. SAY NOTHING YOU WOULD NOT SAY ALOUD.","YOU ARE "+d.you);
  for(var i=0;i<L.length;i++)sys(L[i])
}
// The room was taken down: leave nothing on the screen and stop asking.
function gone(){
  dead=1;clearTimeout(timer);document.title="";document.body.textContent="";document.body.className="x";
  try{localStorage.removeItem("echo")}catch(e){}
  throw 0
}
function poll(){
  if(dead)return;clearTimeout(timer);
  var u=cur,first=!booted;
  fetch(u+(u.indexOf("?")<0?"?":"&")+"s="+sid+"&since="+since+"&_="+Date.now(),{cache:"no-store"}).then(function(r){if(r.status==404&&!(first&&u===FAST))gone();return r.json()}).then(function(d){
    fails=0;if(d.tag){$("tag").textContent=d.tag;document.title=d.tag}skew=d.now-Date.now();ttl=d.ttl;
    if(!booted)boot(d);else if(d.you!==you)sys("THE FREQUENCY WAS RESET. YOU ARE NOW "+d.you);
    you=d.you;
    if(was&&d.here>was)sys("SOMEONE TUNED IN");else if(d.here<was)sys("A SIGNAL FADED");
    was=d.here;if(d.messages.length)stir=Date.now();
    $("here").textContent=two(d.here)+" ON FREQUENCY";
    for(var i=0;i<d.messages.length;i++)add(d.messages[i]);
    open=d.open;inp.disabled=!open;
    if(Date.now()>hold)st.textContent=open?(d.here<2?"LISTENING // YOU ARE ALONE HERE":"LISTENING"):"FREQUENCY CLOSED";
  }).catch(function(){
    if(dead)return;
    // The quick door did not answer as the room on the first try: use the ordinary one from now on.
    if(first&&u===FAST&&cur===FAST){cur=API;fails=-1}
    fails++;if(fails)say("SIGNAL LOST // RETRYING")
  }).then(function(){
    if(dead)return;decay();
    // Quick while people are talking, slower as the room goes quiet.
    var q=Date.now()-stir,base=q<45e3?2500:q<3e5?5e3:8e3;
    if(!document.hidden)timer=setTimeout(poll,cur!==u?0:Math.min(base*(1+fails),2e4))
  })
}
function count(){$("n").textContent=200-inp.value.length}
inp.oninput=function(){count();stir=Date.now()};
$("f").onsubmit=function(e){
  e.preventDefault();var v=inp.value.replace(/\s+/g," ").replace(/^ | $/g,"");
  if(!v||busy||!open)return;busy=1;
  stir=Date.now();fetch(cur,{method:"POST",headers:{"Content-Type":"application/json"},body:JSON.stringify({s:sid,m:v})}).then(function(r){if(r.status==404)gone();return r.json().then(function(d){
    if(r.status==200){inp.value="";count();feed.scrollTop=feed.scrollHeight;poll()}
    else if(r.status==429)say("COOLING // WAIT "+Math.ceil(d.wait/1e3)+"S",2500);
    else if(r.status==403)say("FREQUENCY CLOSED",2500);
    else say("NOT CARRIED",2500)
  })}).catch(function(){if(!dead)say("NOT SENT // SIGNAL LOST",2500)}).then(function(){busy=0})
};
document.addEventListener("visibilitychange",function(){if(!document.hidden)poll()});
if(window.visualViewport)visualViewport.addEventListener("resize",function(){document.body.style.height=visualViewport.height+"px";feed.scrollTop=feed.scrollHeight});
poll()
})();
</script>
</body>
</html>
