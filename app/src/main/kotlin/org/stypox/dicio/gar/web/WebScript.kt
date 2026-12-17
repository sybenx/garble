package org.stypox.dicio.gar.web

/**
 * The script Garble puts in every page: finds elements by what they are, runs steps, and, while
 * something listens, records the user's clicks and typing as steps (`GarWeb.post('rec', json)`).
 */
object WebScript {
    val SOURCE = """
(function(){
if(window.__gar)return; var G=window.__gar={};
function vis(e){if(!e||!e.getClientRects||!e.getClientRects().length)return false;var s=getComputedStyle(e);return s.visibility!=='hidden'&&s.display!=='none';}
function txt(e){return((e.innerText||e.value||'')+'').replace(/\s+/g,' ').trim().slice(0,80);}
function lbl(e){var a=e.getAttribute('aria-label');if(a)return a.trim();
 if(e.labels&&e.labels.length)return txt(e.labels[0]);
 var lb=e.getAttribute('aria-labelledby');if(lb){var l=document.getElementById(lb.split(' ')[0]);if(l)return txt(l);}
 return(e.getAttribute('placeholder')||e.getAttribute('title')||e.getAttribute('alt')||'').trim();}
function stable(v){return v&&!/\d{3,}|[a-f0-9]{8,}|^ember|^react|^:r|^mui/i.test(v)?v:'';}
function css(e){var p=[];while(e&&e.nodeType===1&&p.length<7){var s=e.tagName.toLowerCase();var id=stable(e.id);
 if(id){p.unshift(s+'#'+CSS.escape(id));break;}var par=e.parentElement;
 if(par){var sib=[].filter.call(par.children,function(c){return c.tagName===e.tagName});if(sib.length>1)s+=':nth-of-type('+(sib.indexOf(e)+1)+')';}
 p.unshift(s);e=par;}return p.join('>');}
G.describe=function(e){return{tag:e.tagName.toLowerCase(),role:e.getAttribute('role')||'',text:txt(e),label:lbl(e),
 name:e.getAttribute('name')||'',id:stable(e.id),testId:e.getAttribute('data-testid')||e.getAttribute('data-test')||e.getAttribute('data-automation-id')||'',
 type:(e.getAttribute('type')||'').toLowerCase(),href:e.getAttribute('href')||'',css:css(e)};};
function all(sel){try{return[].filter.call(document.querySelectorAll(sel),vis);}catch(_){return[];}}
function q(v){return '"'+String(v).replace(/(["\\])/g,'\\${'$'}1')+'"';}
var CLICKABLE='a,button,input,select,textarea,label,summary,[role],[onclick],[tabindex]';
G.find=function(t){var c;
 if(t.testId){c=all('[data-testid='+q(t.testId)+'],[data-test='+q(t.testId)+'],[data-automation-id='+q(t.testId)+']');if(c.length)return c[0];}
 if(t.id){var e=document.getElementById(t.id);if(vis(e))return e;}
 if(t.name){c=all((t.tag||'')+'[name='+q(t.name)+']');if(c.length)return c[0];}
 var pool=all(t.tag||'*');
 if(t.label){c=pool.filter(function(x){return lbl(x)===t.label});if(c.length)return c[0];}
 if(t.text){c=pool.filter(function(x){return txt(x)===t.text});if(c.length)return c[c.length-1];
  c=all(CLICKABLE).filter(function(x){return txt(x)===t.text});if(c.length)return c[c.length-1];
  var low=t.text.toLowerCase();c=all(CLICKABLE).filter(function(x){return txt(x).toLowerCase().indexOf(low)>=0});if(c.length)return c[c.length-1];}
 if(t.href){c=all('a[href='+q(t.href)+']');if(c.length)return c[0];}
 if(t.type==='password'){c=all('input[type=password]');if(c.length)return c[0];}
 if(t.css){try{var e2=document.querySelector(t.css);if(vis(e2))return e2;}catch(_){}}
 return null;};
function setVal(e,v){if(e.tagName==='SELECT'){e.value=v;}else{var p=e.tagName==='TEXTAREA'?HTMLTextAreaElement.prototype:HTMLInputElement.prototype;
 Object.getOwnPropertyDescriptor(p,'value').set.call(e,v);}
 e.dispatchEvent(new Event('input',{bubbles:true}));e.dispatchEvent(new Event('change',{bubbles:true}));}
/* a new password asked for (new and confirm, often the old one too): the user's to answer, not a sign-in */
function changing(){return all('input[type=password]').length>1;}
G.run=function(s){if(s.optional&&changing())return 'change';var e=G.find(s.target||{});if(!e)return 'missing';G.busy=true;
 try{e.scrollIntoView({block:'center'});
 if(s.do==='click'){if(s.value!=null&&(e.type==='checkbox'||e.type==='radio')&&String(e.checked)===s.value)return 'ok';e.click();return 'ok';}
 if(s.do==='fill'){e.focus();setVal(e,s.value||'');return 'ok';}
 if(s.do==='submit'){if(e.form&&e.form.requestSubmit)e.form.requestSubmit();else e.dispatchEvent(new KeyboardEvent('keydown',{key:'Enter',bubbles:true}));return 'ok';}
 if(s.do==='read')return 'text:'+txt(e);
 return 'unknown';}finally{G.busy=false;}};
G.show=function(t){var low=t.toLowerCase(),best=null,bl=1e9;
 [].forEach.call(document.querySelectorAll('h1,h2,h3,h4,h5,h6,button,a,span,div,p,section,label'),function(e){
  if(!vis(e))return;var x=txt(e).toLowerCase();if(x.indexOf(low)<0||x.length>=bl)return;best=e;bl=x.length;});
 if(!best)return 'missing';var r=best.getBoundingClientRect();return 'ok:'+Math.round((r.top+window.scrollY)*window.devicePixelRatio)+':'+txt(best);};
G.page=function(){return JSON.stringify({url:location.href,signIn:all('input[type=password]').length>0,passwordChange:changing()});};
var REC='a,button,input[type=submit],input[type=button],input[type=checkbox],input[type=radio],label,summary,[role=button],[role=link],[role=menuitem],[role=tab],[role=option],[role=checkbox],[onclick]';
function post(o){if(G.busy||changing())return;o.page=location.host+location.pathname;o.optional=all('input[type=password]').length>0;
 try{GarWeb.post('rec',JSON.stringify(o));}catch(_){}}
function typed(e){return e&&(e.tagName==='TEXTAREA'||(e.tagName==='INPUT'&&/^(text|email|password|number|search|tel|url|)${'$'}/.test((e.getAttribute('type')||'').toLowerCase())));}
function fill(e){var t=(e.getAttribute('type')||'').toLowerCase();post({do:'fill',target:G.describe(e),value:e.value,secret:t==='password'?'1':null});}
document.addEventListener('click',function(ev){var e=ev.target.closest?(ev.target.closest(REC)||ev.target):ev.target;
 if(G.readMode){ev.preventDefault();ev.stopPropagation();G.readMode=false;post({do:'read',target:G.describe(e)});return;}
 if(typed(e)||e.tagName==='SELECT')return;
 var o={do:'click',target:G.describe(e)};if(e.type==='checkbox'||e.type==='radio')o.value=String(e.checked);post(o);},true);
document.addEventListener('change',function(ev){var e=ev.target;if(typed(e)||e.tagName==='SELECT')fill(e);},true);
document.addEventListener('keydown',function(ev){var e=ev.target;if(ev.key==='Enter'&&typed(e)&&e.tagName==='INPUT'){fill(e);post({do:'submit',target:G.describe(e)});}},true);
})();
""".trimIndent()
}
