const statusText=document.getElementById('status'),start=document.getElementById('start'),stage=document.getElementById('stage');
const form=document.getElementById('launch-form'),fps=document.getElementById('target-fps');
const autoFps=document.getElementById('auto-fps'),aspect=document.getElementById('aspect');
const showFps=document.getElementById('show-fps'),unlockAll=document.getElementById('unlock-all-levels');
let unlockAuthorized=false;
const landscape=document.getElementById('landscape-ui'),volume=document.getElementById('sfx-volume');
const canvas=document.getElementById('canvas');
const musicVolume=document.getElementById('music-volume'),launchFullscreen=document.getElementById('launch-fullscreen');
const muteAudio=document.getElementById('mute-audio');
const saveToolsReady=import('./save-tools.js'),lineupToolsReady=import('./lineups.js');
const progressToolsReady=import('./progress-storage.js');
const lineupStorageReady=import('./lineup-storage.js');
const localStorageReady=import('./local-save-storage.js');
const startupToolsReady=import('./startup.js');
let progressStorage,lineupStorage,localSaveStorage,cloudUploads=0;
let diagnostics;
const diagnosticsReady=import('./diagnostics.js').then(({createDiagnostics})=>{
 diagnostics=createDiagnostics({storage:localStorage,defaultEnabled:window.PVZWebConfig?.diagnosticsDefault===true,
  environment:()=>({version:window.PVZGraphicsConfig?.version,memoryModel:Module?.pvzMemoryModel||(window.PVZGraphicsConfig?.memory64?'wasm64':'wasm32'),userAgent:navigator.userAgent.replace(/\b(Buvid|sessionID)\/\S+/gi,'$1/[redacted]'),platform:navigator.platform}),
  readState:()=>{
   const audio=Module?.pvzMusic,context=audio?.context;
   return {phase:startupPhase,backend:Module?.pvzSelectedBackend,running,hidden:document.hidden,
    visibilityState:document.visibilityState,focused:document.hasFocus(),
    wallTimeMs:Date.now(),monotonicMs:performance.now(),
    wasmBytes:Module?.pvzMemory?.buffer.byteLength??null,
    persistentStorage:localSaveStorage?.persistent??null,
    // Optional Chromium heap metric, not portable and not process RSS.
    jsHeapBytes:performance.memory?.usedJSHeapSize??null,
    loaded:!!Module?._pvz_web_loading_complete?.(),draws:Module?._pvz_web_draws?.(),updates:Module?._pvz_web_updates?.(),scene:Module?._pvz_web_scene?.(),
    canvas:[canvas.width,canvas.height],audio:{backend:audio?.backend,state:context?.state,time:context?.currentTime,
     sampleRate:context?.sampleRate,baseLatency:context?.baseLatency,outputLatency:context?.outputLatency,
     buffers:audio?.sound?.sources.size,channels:audio?.sound?.channels.size,voices:audio?.voices.size,
     disabled:audio?.disabled,error:audio?.error?.slice(0,1000),masterGain:audio?.master?.gain.value,
     syncStalled:audio?.syncStalled,pendingSync:audio?.flushes.size,
     // Opt-in diagnostic snapshots only. Read the existing cached reports;
     // never flush/query the audio worker or sample PCM from this callback.
     voiceStates:audio?.voices?Array.from(audio.voices.values()).slice(0,8).map(v=>({
      id:v.id,stream:v.stream,playing:v.playing,paused:v.paused,gain:v.gain,
      position:v.position,tempo:v.tempo,speed:v.speed})):[]}};
  }});
 const checkbox=document.getElementById('diagnostics-enabled');checkbox.checked=diagnostics.enabled;
 if(window.PVZWebConfig?.diagnosticsDefault){document.getElementById('advanced-settings').open=true;document.getElementById('diagnostics-label').textContent='记录运行诊断（此诊断包默认开启）'}
 checkbox.onchange=()=>{diagnostics.setEnabled(checkbox.checked);if(checkbox.checked&&running)diagnostics.start()};
 diagnostics.record('page-ready');
});
async function showDiagnostics(){
 await diagnosticsReady;diagnostics.record('export');
 document.getElementById('diagnostics-text').value=JSON.stringify(diagnostics.report(),null,2);
 const dialog=document.getElementById('diagnostics-dialog');if(!dialog.open)dialog.showModal();
}
document.getElementById('export-diagnostics').onclick=()=>showDiagnostics();
document.getElementById('diagnostics-close').onclick=()=>document.getElementById('diagnostics-dialog').close();
document.getElementById('diagnostics-copy').onclick=async()=>{
 const text=document.getElementById('diagnostics-text');try{await navigator.clipboard.writeText(text.value)}catch{text.focus();text.select()}
};
document.getElementById('diagnostics-download').onclick=()=>{
 const text=document.getElementById('diagnostics-text').value,file=new File([text],'pvz-diagnostics.json',{type:'application/json'});
 const url=URL.createObjectURL(file),link=document.createElement('a');link.href=url;link.download=file.name;document.body.appendChild(link);link.click();link.remove();setTimeout(()=>URL.revokeObjectURL(url),30000);
};
window.addEventListener('pagehide',event=>{diagnostics?.pagehide(JSON.stringify({persisted:event.persisted,trusted:event.isTrusted}));localSaveStorage?.flush().catch(()=>{})});
window.addEventListener('pageshow',event=>{
 diagnostics?.lifecycle('pageshow',JSON.stringify({persisted:event.persisted,trusted:event.isTrusted}));
 if(running&&!document.hidden){Module._pvz_web_focus?.(1);Module.pvzMusic?.resumeIfInterrupted()}
});
for(const type of ['freeze','resume'])document.addEventListener(type,event=>diagnostics?.lifecycle(type,JSON.stringify({trusted:event.isTrusted})));
function cloudUploadState(active){cloudUploads+=active?1:-1;document.getElementById('cloud-upload-warning').hidden=cloudUploads===0}
function lineupStatus(message){document.getElementById('lineup-cloud-status').textContent=message}
function saveLineups(){lineupStorage.save().catch(error=>lineupStatus('阵型库云同步未完成：'+error.message+'；本地阵型已保留'))}
async function synchronizeProgress(){
 const results=await Promise.allSettled([progressStorage.save(true),lineupStorage.save(true)]);
 for(let i=0;i<results.length;i++)if(results[i].status==='rejected')document.getElementById(i?'lineup-cloud-status':'cloud-status').textContent='自动同步暂未完成，继续使用本地存档：'+results[i].reason.message;
}

const mobileUA=/Android|iPhone|iPad|iPod/i.test(navigator.userAgent);
const mobileInput=mobileUA||
 (navigator.platform==='MacIntel'&&navigator.maxTouchPoints>1)||matchMedia('(pointer:coarse)').matches;
const saveRoot='/persist/development-v331';
const storageKey='pvz_perf_web_launcher_v1';
// Distribution policy is read once, outside the game loop and user preferences.
const webConfig=window.PVZWebConfig;

void import('./runtime-selection.js').then(({highResolutionLink})=>{
 const hdUrl=highResolutionLink(webConfig);
 if(hdUrl){
  const link=document.getElementById('high-resolution');
  link.href=hdUrl;
  link.hidden=false;
  const target=new URL(hdUrl);
  const slug=target.hostname==='www.bilibili.com' && /^\/toy\/([\w-]+)\/index\.html$/.exec(target.pathname)?.[1];
  if(slug)link.onclick=async event=>{
   if(webConfig.bypassBilibiliChecks||typeof globalThis.toy?.navigate!=='function')return;
   event.preventDefault();
   try{await globalThis.toy.navigate({type:'toy',id:slug})}
   catch{
    link.onclick=null;
    document.getElementById('reward-status').textContent='请再次点击“高清版”，使用网页链接进入。';
   }
  };
 }
});
if(typeof webConfig?.bypassBilibiliChecks!=='boolean')throw Error('缺少有效的 web-config.js 配置');
const fixedMobileRate=mobileUA&&!webConfig.bypassBilibiliChecks;
let fpsTimer=0;
if(!fixedMobileRate)import('./frame-rate.js').then(({createFrameRateObserver})=>{
 Module.pvzObserveFrame=createFrameRateObserver(rate=>{
  if(refreshRate===rate)return;
  refreshRate=rate;Module.pvzRefreshRate=rate;
  if(running)Module._pvz_web_refresh_rate?.(rate);
  updateControls();
 });
});
function startFps(){const label=document.getElementById("game-fps");clearInterval(fpsTimer);fpsTimer=0;label.hidden=!showFps.checked;if(label.hidden)return;let time=performance.now(),draws=Module._pvz_web_draws();fpsTimer=setInterval(()=>{const now=performance.now(),next=Module._pvz_web_draws();label.textContent="FPS "+((next-draws)*1000/(now-time)).toFixed(1);time=now;draws=next},1000)}
let runtimeReady=false,running=false,formEdited=false,refreshRate=60,resizeScheduled=false,lastWidth=0,lastHeight=0;
function readPreferences(){try{return JSON.parse(localStorage.getItem(storageKey)||'{}')||{}}catch{return {}}}
function normalizePreferences(value){
 const finite=(x,fallback)=>Number.isFinite(Number(x))?Number(x):fallback;
 return {targetFps:Math.max(10,Math.min(1000000000,Math.round(finite(value.targetFps,mobileUA?60:100)))),
  autoDetectFrameRate:!fixedMobileRate&&(typeof value.autoDetectFrameRate==='boolean'?value.autoDetectFrameRate:!mobileUA),landscapeUI:value.landscapeUI===true,showFps:value.showFps===true,unlockAllLevels:value.unlockAllLevels===true,
  sfxVolume:Math.max(0,Math.min(100,Math.round(finite(value.sfxVolume,100)))),
  musicVolume:Math.max(0,Math.min(100,Math.round(finite(value.musicVolume,100)))),muted:Number(value.muted)>0?1:0,
  fullscreen:typeof value.screenMode==='string'?value.screenMode==='fullscreen':value.fullscreen===true,
  aspect:['auto','4:3','16:9','21:9'].includes(value.aspect)?value.aspect:'auto'};
}
function fillPreferences(value){const p=normalizePreferences(value);fps.value=p.targetFps;autoFps.checked=p.autoDetectFrameRate;showFps.checked=p.showFps;unlockAll.checked=p.unlockAllLevels;landscape.checked=p.landscapeUI;volume.value=p.sfxVolume;musicVolume.value=p.musicVolume;muteAudio.checked=p.muted===1;launchFullscreen.checked=p.fullscreen;aspect.value=p.aspect;updateControls()}
function preferences(){return normalizePreferences({targetFps:fps.value,autoDetectFrameRate:autoFps.checked,showFps:showFps.checked,unlockAllLevels:unlockAll.checked,landscapeUI:landscape.checked,sfxVolume:volume.value,musicVolume:musicVolume.value,muted:muteAudio.checked?1:0,fullscreen:launchFullscreen.checked,aspect:aspect.value})}
function showError(message){
 // Safari stacks can contain only frames, omitting the exception name/message.
 // Keep both before persisting or rendering, otherwise a useful trap becomes
 // an anonymous list of wasm-function numbers.
 const summary=String(message),stack=message?.stack;
 const description=stack?(stack.includes(summary)?stack:summary+'\n'+stack):summary;
 diagnostics?.record('error',description);
 startupMonitor?.stop();document.getElementById('startup-status').hidden=true;
 clearInterval(fpsTimer);fpsTimer=0;
 const box=document.getElementById('error');box.hidden=false;box.replaceChildren();
 const heading=document.createElement('h2');heading.textContent='游戏未能正常启动或运行';
 const details=document.createElement('pre');
 details.textContent=description+'\n\nWasm 位数：'+(Module?.pvzMemoryModel||'检测中')+'\n图形接口：'+(Module?.pvzSelectedBackend||'检测中')+
  '\n'+(document.getElementById('graphics-capabilities').textContent||'')+'\n\n启动阶段：'+startupPhase+
  '\n音频：'+(Module?.pvzMusic?.backend||'尚未初始化')+' / '+(Module?.pvzMusic?.context?.state||'未创建')+
  '\nWasm 内存：'+(Module?.pvzMemory?.buffer.byteLength??'未知')+' 字节；画布：'+canvas.width+' × '+canvas.height+
  '\n可见尺寸：'+Math.round(canvas.getBoundingClientRect().width)+' × '+Math.round(canvas.getBoundingClientRect().height)+
  (Module?.pvzWebGLCreationError?'\nWebGL 上下文创建详情：'+Module.pvzWebGLCreationError:'')+
  '\n版本：'+(window.PVZGraphicsConfig?.version||'未知')+'\n浏览器：'+navigator.userAgent;
 const actions=document.createElement('div');actions.className='error-actions';
 const retry=document.createElement('button');retry.type='button';retry.textContent='重新加载';retry.onclick=()=>location.reload();actions.append(retry);
 if(Module?.pvzSelectedBackend==='webgpu'&&window.PVZGraphicsConfig?.fallback&&Module.pvzGraphicsCapabilities?.webgl){
  const fallback=document.createElement('button');fallback.id='graphics-retry-webgl';fallback.type='button';fallback.textContent='改用 WebGL 2';
  fallback.onclick=()=>{try{localStorage.setItem('pvz_graphics_backend','webgl');location.reload()}catch(error){details.textContent+='\n无法保存图形接口选择：'+error.message}};
  actions.prepend(fallback);
 }
 const copy=document.createElement('button');copy.type='button';copy.className='secondary';copy.textContent='复制错误信息';
 copy.onclick=async()=>{try{await navigator.clipboard.writeText(details.textContent);copy.textContent='已复制'}catch{copy.textContent='请选中上方文字复制'}};actions.append(copy);
 const diagnosticButton=document.createElement('button');diagnosticButton.type='button';diagnosticButton.textContent='导出诊断记录';diagnosticButton.onclick=()=>showDiagnostics();actions.append(diagnosticButton);
 box.append(heading,details,actions);console.error(message);
}
function updateControls(){
 autoFps.disabled=fixedMobileRate;fps.disabled=autoFps.checked;
 document.getElementById('volume-value').value=volume.value;document.getElementById('music-value').value=musicVolume.value;
 document.getElementById('target-fps-info').textContent=mobileUA?'手机建议值：60 FPS，可手动调整；实际绘制受浏览器与屏幕限制。':'最低 10 FPS；实际绘制受浏览器与屏幕限制。';
 document.getElementById('refresh-info').textContent=fixedMobileRate?'手机 B 站环境不检测刷新率；默认目标为 60 FPS。':`浏览器绘制节奏约 ${refreshRate} Hz（估算），自动跟随开启时在运行中更新。`;
 scheduleResize();
}
function viewportFor(width,height,mode,minimumWidth=800){
 const requested=mode==='auto'?width/height:Number(mode.split(':')[0])/Number(mode.split(':')[1]);
 const logicalWidth=Math.round(Math.max(minimumWidth,Math.min(1400,requested*600)));
 const ratio=logicalWidth/600,cssWidth=Math.min(width,height*ratio);
 return {width:logicalWidth,height:600,cssWidth,cssHeight:cssWidth/ratio};
}
let toyContainerState=null;
function measureView(){
 const visual=window.visualViewport;
 return visual?.width>0&&visual.height>0
  ? {width:visual.width,height:visual.height,left:visual.offsetLeft,top:visual.offsetTop}
  : {width:innerWidth,height:innerHeight,left:0,top:0};
}
function fitPortraitStage(view){
 const style=getComputedStyle(stage);
 const positive=value=>Number.isFinite(value)&&value>0?value:0;
 const insets=edges=>edges.map(edge=>positive(parseFloat(style.getPropertyValue('--system-safe-'+edge))));
 const toy=toyContainerState?.orientation==='landscape'?null:toyContainerState?.safeArea;
 const fitInsets=(edges,extent)=>{
  const system=insets(edges);
  const combined=edges.map((edge,i)=>Math.max(system[i],positive(toy?.[edge])));
  // An inset pair that consumes more than half the view cannot be used for the game.
  if(combined[0]+combined[1]<=extent/2)return combined;
  if(system[0]+system[1]<=extent/2)return system;
  return [0,0];
 };
 const [top,bottom]=fitInsets(['top','bottom'],view.height);
 const [left,right]=fitInsets(['left','right'],view.width);
 const safeWidth=view.width-left-right,safeHeight=view.height-top-bottom;
 stage.style.setProperty('--portrait-width',safeHeight+'px');
 stage.style.setProperty('--portrait-height',safeWidth+'px');
 stage.style.setProperty('--portrait-x',(view.left+left+safeWidth/2)+'px');
 stage.style.setProperty('--portrait-y',(view.top+top+safeHeight/2)+'px');
}
function fitCanvas(){
 resizeScheduled=false;
 if(running&&Module.pvzTextInput?.active)return; // The soft keyboard must not rotate/resize the game underneath an editor.
 const mobile=mobileInput,playing=document.body.classList.contains('playing');
 const viewport=measureView();
 const rotate=mobile&&playing&&viewport.height>viewport.width;
 document.body.classList.toggle('portrait-game',rotate);
 if(rotate)fitPortraitStage(viewport);
 const bounds=stage.getBoundingClientRect();if(bounds.width<1||bounds.height<1)return;
 const p=preferences(),w=stage.clientWidth,h=playing?stage.clientHeight:Math.max(1,innerHeight-document.querySelector('header').offsetHeight-document.querySelector('footer').offsetHeight);
 const view=viewportFor(mobile&&!playing?Math.max(w,h):w,mobile&&!playing?Math.min(w,h):h,p.aspect,running&&Module.pvzLandscapeActive?890:800);
 canvas.style.width=`${view.cssWidth}px`;canvas.style.height=`${view.cssHeight}px`;
 const dpr=devicePixelRatio||1;
 const scale=Math.min(1,view.cssWidth*dpr/view.width,view.cssHeight*dpr/view.height);
 const pixelWidth=Math.max(1,Math.floor(view.width*scale)),pixelHeight=Math.max(1,Math.floor(view.height*scale));
 Module.pvzViewport={width:view.width,height:view.height,pixelWidth,pixelHeight};
 document.getElementById('viewport-info').textContent=`${view.width} × 600 · ${(view.width/600).toFixed(2)}:1`;
 if(running&&runtimeReady&&(lastWidth!==pixelWidth||lastHeight!==pixelHeight)){Module._pvz_web_resize(pixelWidth,pixelHeight);lastWidth=pixelWidth;lastHeight=pixelHeight}
 return view;
}
function scheduleResize(){if(!resizeScheduled){resizeScheduled=true;requestAnimationFrame(fitCanvas)}}
let settleResizeTimer;
function scheduleSettledResize(){
 scheduleResize();
 clearTimeout(settleResizeTimer);
 settleResizeTimer=setTimeout(scheduleResize,320);
}

function pointerPosition(x,y){
 const b=canvas.getBoundingClientRect();
 return document.body.classList.contains('portrait-game')?
  {x:(y-b.top)/b.height,y:1-(x-b.left)/b.width}:{x:(x-b.left)/b.width,y:(y-b.top)/b.height};
}
// SDL's DOM coordinate conversion does not invert CSS rotation. Feed already
// mapped pointer events into its queue; keep keys, text and wheel on SDL.
const activePointers=new Map();
function cancelPointer(id){
 const pointer=activePointers.get(id);if(!pointer)return;
 activePointers.delete(id);
 Module._pvz_web_pointer?.(pointer.touch?6:7,id,0,0,pointer.button,performance.now());
 if(canvas.hasPointerCapture(id))canvas.releasePointerCapture(id);
}
function cancelPointers(){for(const id of activePointers.keys())cancelPointer(id)}
for(const type of ['pointerdown','pointermove','pointerup','pointercancel'])canvas.addEventListener(type,e=>{
 if(!running||!Module._pvz_web_pointer)return;
 if(type==='pointercancel'){cancelPointer(e.pointerId);return}
 if(type==='pointerdown'){
  // preventDefault below suppresses the browser's normal focus transfer. A Toy
  // sidebar belongs to the parent document, so explicitly refocus our iframe.
  window.focus();
  if(Module.pvzTextInput?.active)Module.pvzTextInput.focus();else canvas.focus({preventScroll:true});
  // A genuine canvas press can restore application focus even when a mobile
  // Toy host ignores window.focus(). This queues focus before the touch itself.
  Module._pvz_web_focus?.(1);
  Module.pvzMusic?.resumeIfInterrupted();
  activePointers.set(e.pointerId,{touch:e.pointerType!=='mouse',button:e.button+1});
 }
 const p=pointerPosition(e.clientX,e.clientY),touch=e.pointerType!=='mouse';
 const kind=touch?(type==='pointerdown'?3:type==='pointermove'?4:type==='pointerup'?5:6):
  type==='pointerdown'?1:type==='pointerup'?2:0;
 if(type==='pointerdown')canvas.setPointerCapture(e.pointerId);
 Module._pvz_web_pointer(kind,e.pointerId,p.x,p.y,e.button+1,e.timeStamp);
 if(type==='pointerup'){
  activePointers.delete(e.pointerId);
  if(canvas.hasPointerCapture(e.pointerId))canvas.releasePointerCapture(e.pointerId);
 }
 e.preventDefault();
});
canvas.addEventListener('lostpointercapture',e=>cancelPointer(e.pointerId));
window.addEventListener('blur',event=>{diagnostics?.lifecycle('blur',JSON.stringify({trusted:event.isTrusted}));cancelPointers();Module._pvz_web_focus?.(0)});
window.addEventListener('focus',event=>{diagnostics?.lifecycle('focus',JSON.stringify({trusted:event.isTrusted}));if(!document.hidden){Module._pvz_web_focus?.(1);if(running)Module.pvzMusic?.resumeIfInterrupted()}});
document.addEventListener('visibilitychange',event=>{diagnostics?.lifecycle('visibilitychange',JSON.stringify({trusted:event.isTrusted}));if(document.hidden){cancelPointers();localSaveStorage?.flush().catch(()=>{})}else if(running)Module.pvzMusic?.resumeIfInterrupted();Module._pvz_web_focus?.(document.hidden?0:1)});
window.addEventListener('keydown',()=>{if(running)Module.pvzMusic?.resumeIfInterrupted()});
for(const type of ['mousedown','mousemove','mouseup','touchstart','touchmove','touchend','touchcancel'])
 canvas.addEventListener(type,e=>{if(running){e.preventDefault();e.stopImmediatePropagation()}},{capture:true,passive:false});
window.addEventListener('resize',scheduleResize);
window.visualViewport?.addEventListener('resize',scheduleResize);
window.visualViewport?.addEventListener('scroll',scheduleResize);
async function measureRefreshRate(){
 const samples=[];let previous;for(let i=0;i<25;i++)await new Promise(resolve=>requestAnimationFrame(time=>{if(previous!==undefined){const dt=time-previous;if(dt>=1&&dt<=100)samples.push(dt)}previous=time;resolve()}));
 if(samples.length>=12){samples.sort((a,b)=>a-b);const raw=1000/samples[Math.floor(samples.length/2)];const rates=[10,15,20,24,30,48,50,60,72,75,90,100,120,144,165,180,200,240,360,480];const nearest=rates.reduce((a,b)=>Math.abs(b-raw)<Math.abs(a-raw)?b:a);refreshRate=Math.max(10,Math.round(Math.abs(nearest-raw)/raw<.035?nearest:raw))}
 Module.pvzRefreshRate=refreshRate;updateControls();return refreshRate;
}
function loadNativeSettings(){try{return JSON.parse(Module.FS.readFile(saveRoot+'/settings.json',{encoding:'utf8'}))||{}}catch{return {}}}
async function saveSettings(p){
 const settings={...loadNativeSettings(),targetFps:p.autoDetectFrameRate?refreshRate:p.targetFps,
  autoDetectFrameRate:p.autoDetectFrameRate,landscapeUI:p.landscapeUI&&Module.pvzViewport.width>=890,
  unlockAllLevels:p.unlockAllLevels,sfxVolume:p.sfxVolume,musicVolume:p.musicVolume,muted:p.muted,screenMode:p.fullscreen?'fullscreen':'windowed',customScale:0,hdr:false};
 Module.pvzLandscapeActive=settings.landscapeUI;
 Module.FS.writeFile(saveRoot+'/settings.json',JSON.stringify(settings,null,2)+'\n');
 try{localStorage.setItem(storageKey,JSON.stringify(p))}catch{}
 await localSaveStorage.flush();
}
function clearUserSaves(){
 const fs=Module.FS;
 function remove(path){const stat=fs.lstat(path);if(fs.isDir(stat.mode)){for(const name of fs.readdir(path))if(name!=='.'&&name!=='..')remove(path+'/'+name);fs.rmdir(path)}else fs.unlink(path)}
 for(const name of fs.readdir(saveRoot))if(name!=='.'&&name!=='..'&&name!=='settings.json')remove(saveRoot+'/'+name);
}
async function installBaseline(){
 if(running)throw Error('请先退出游戏，再替换存档');
 const {loadSaveBundle}=await saveToolsReady;
 const files=await loadSaveBundle();
 clearUserSaves();
 for(const [name,bytes] of Object.entries(files))Module.FS.writeFile(saveRoot+'/'+name,bytes);
 await syncSaves();
}
function syncSaves(reconcile=false){return (reconcile?localSaveStorage.sync():localSaveStorage.flush()).then(()=>{document.getElementById('save-local').hidden=true;document.getElementById('local-save-status').textContent='本地存档已写入浏览器'},error=>{document.getElementById('save-local').hidden=false;document.getElementById('local-save-status').textContent='本地保存失败：'+error.message+'。请重试，不要刷新页面。';throw error})}
async function preparePersistentFiles(){
 const {LocalSaveStorage}=await localStorageReady;
 localSaveStorage=new LocalSaveStorage(Module.FS,{legacyFileSystem:Module.IDBFS,report:message=>{document.getElementById('save-local').hidden=false;document.getElementById('local-save-status').textContent=message}});
 await localSaveStorage.prepare();
 Module.FS.mkdirTree(saveRoot);
 const {ProgressStorage}=await progressToolsReady;
 progressStorage=new ProgressStorage(Module.FS,saveRoot,{cloudEnabled:!webConfig.bypassBilibiliChecks,
  sharedStorageId:webConfig.sharedStorageId,canApplyRemote:()=>!running,onRestore:()=>syncSaves(),
  provideToy:async()=>(await import('./rewards.js')).provideBilibiliToy(),
  report:message=>{document.getElementById('cloud-status').textContent=message},
  uploadState:cloudUploadState});
 if(await progressStorage.prepare())await syncSaves();
 const {LineupStorage}=await lineupStorageReady;
 lineupStorage=new LineupStorage(localStorage,{cloudEnabled:!webConfig.bypassBilibiliChecks,remote:()=>progressStorage.remote(),report:lineupStatus,uploadState:cloudUploadState});
 await lineupStorage.prepare();
 if(webConfig.bypassBilibiliChecks&&!Module.FS.analyzePath(saveRoot+'/users.dat').exists)await installBaseline();
 progressStorage.watchProfileWrites();
}
const rewardStatus=document.getElementById('reward-status');
document.getElementById('coin-video').href='https://www.bilibili.com/video/'+webConfig.rewardVideoBvid+'/';
document.getElementById('coin-video').onclick=event=>{
 if(webConfig.bypassBilibiliChecks||typeof globalThis.toy?.navigate!=='function')return;
 event.preventDefault();
 // Call within the click activation; awaiting SDK loading would lose it.
 globalThis.toy.navigate({type:'video',id:webConfig.rewardVideoBvid}).catch(error=>{
  rewardStatus.textContent='视频跳转失败：'+(error.message||error)+'；请再次点击网页链接。';
  document.getElementById('coin-video').onclick=null;
 });
};
if(!webConfig.bypassBilibiliChecks)import('./rewards.js').then(async m=>{
 const toy=await m.provideBilibiliToy();
 let notified=false;
 const apply=state=>{
  toyContainerState=state;
  scheduleSettledResize();
 };
 if(typeof toy?.onContainerChange==='function')await toy.onContainerChange(state=>{notified=true;apply(state)});
 if(!notified && typeof toy?.getContainerState==='function'){
  const state=await toy.getContainerState();if(!notified)apply(state);
 }
}).catch(()=>{});
rewardStatus.textContent=webConfig.bypassBilibiliChecks?'本地版：已绕过 B 站接口。':'给 '+webConfig.rewardVideoBvid+' 投满两个币，解锁自定义存档（含用户进度、布阵与 DAT64 导入／导出）；作者本人可直接使用。';
let rewardBusy=false;
async function authorize(){const {authorizeReward,provideBilibiliToy}=await import('./rewards.js');await authorizeReward(webConfig,provideBilibiliToy)}
unlockAll.addEventListener('change',async()=>{
 if(!unlockAll.checked)return;
 rewardBusy=true;unlockAll.disabled=true;start.disabled=true;
 try{await authorize();unlockAuthorized=true;rewardStatus.textContent='已解锁全部关卡与 Limbo 入口。'}
 catch(error){unlockAll.checked=false;unlockAuthorized=false;rewardStatus.textContent=error.message||String(error)}
 finally{rewardBusy=false;unlockAll.disabled=false;start.disabled=!runtimeReady}
});
import('./save-editor-host.js').then(({connectSaveEditor})=>connectSaveEditor({
 module:Module,root:saveRoot,ready:()=>runtimeReady,idle:()=>!rewardBusy,running:()=>running,
 setActive:active=>{rewardBusy=active;start.disabled=active||!runtimeReady},
 authorize,sync:syncSaves,tools:saveToolsReady,lineups:lineupToolsReady,
 library:()=>lineupStorage.library,onLineupsChanged:saveLineups,
 status:message=>{rewardStatus.textContent=message}
})).catch(showError);
import('./save-maintenance.js').then(({connectSaveMaintenance})=>connectSaveMaintenance({
 module:Module,root:saveRoot,ready:()=>runtimeReady,idle:()=>!rewardBusy,running:()=>running,
 setActive:active=>{rewardBusy=active;start.disabled=active||!runtimeReady},sync:syncSaves,tools:saveToolsReady,mobile:mobileInput
})).catch(showError);
async function progressAction(operation){
 if(!runtimeReady||running||rewardBusy)return;
 rewardBusy=true;start.disabled=true;
 try{await operation()}catch(error){document.getElementById('cloud-status').textContent=error.message}
 finally{rewardBusy=false;start.disabled=false}
}
document.getElementById('save-local').onclick=()=>progressAction(async()=>{
 await syncSaves(true);document.getElementById('local-save-status').textContent='本地存档已写入浏览器';
});
let startupPhase='页面初始化',startupMonitor=null;
function setStartupPhase(phase){startupPhase=phase;startupMonitor?.setPhase(phase);diagnostics?.record('phase',phase)}
function startupDeadline(promise,phase,milliseconds=30000){
 setStartupPhase(phase);let timer;
 return Promise.race([promise,new Promise((_,reject)=>{timer=setTimeout(()=>reject(Error(phase+'超时，请重新加载；若持续失败，请复制错误信息反馈。')),milliseconds)})]).finally(()=>clearTimeout(timer));
}
async function setBrowserFullscreen(enabled){
 // A host may reject, throw synchronously, or implement a return value without a Promise.
 try{
  if(enabled){
   if(!document.fullscreenElement&&document.fullscreenEnabled!==false)
    await document.documentElement.requestFullscreen?.();
  }else if(document.fullscreenElement){
   await document.exitFullscreen?.();
  }
 }catch(error){console.warn('浏览器未允许全屏',error)}
}
document.addEventListener('fullscreenchange',scheduleSettledResize);
async function returnToSettings(){
 diagnostics?.quit();
 Module.pvzMusic.close();Module.pvzMusic.context?.suspend().catch(console.warn);
 clearInterval(fpsTimer);fpsTimer=0;startupMonitor?.stop();document.getElementById('startup-status').hidden=true;
 document.getElementById('game-fps').hidden=true;
 Module.pvzTextInput.hide();cancelPointers();
 try{await syncSaves();document.getElementById('local-save-status').textContent='本地存档已写入浏览器'}catch(error){document.getElementById('local-save-status').textContent='本地保存失败：'+error.message+'。请重试保存或导出 DAT64，不要刷新页面。'}
 void setBrowserFullscreen(false);
 running=false;if(!webConfig.bypassBilibiliChecks)void import('./rewards.js').then(m=>m.setToyPlaying(false));document.body.classList.remove('playing','portrait-game');stage.classList.remove('running');
 await synchronizeProgress();

 document.documentElement.classList.remove('playing');window.scrollTo(0,0);
 for(const input of form.elements)input.disabled=false;
 formEdited=false;fillPreferences({...readPreferences(),...loadNativeSettings()});
 document.getElementById('graphics-backend').disabled=document.getElementById('graphics-backend').options.length<2;
 document.getElementById('memory-model').disabled=document.getElementById('memory-model').options.length<2;

 statusText.textContent='准备就绪';startupPhase='设置页面';start.disabled=false;scheduleResize();
}
canvas.addEventListener('webglcontextcreationerror',event=>{Module.pvzWebGLCreationError=event.statusMessage||'浏览器未提供创建失败的详情'});
canvas.addEventListener('webglcontextlost',event=>{event.preventDefault();showError('WebGL 图形上下文丢失，浏览器已停止绘制。请重新加载。')});
var Module={canvas,pvzSetLandscapePreference(enabled){
 landscape.checked=enabled;
 try{localStorage.setItem(storageKey,JSON.stringify(preferences()))}catch{}
},locateFile:name=>webAsset(name),pvzRefreshRate:60,pvzMobileInput:mobileInput,
 pvzStartupPhase:setStartupPhase,
 pvzSetFullscreen:enabled=>{void setBrowserFullscreen(enabled)},
 pvzOnQuit:()=>returnToSettings().catch(showError),
 print:message=>console.log(message),printErr:message=>console.error(message),onAbort:showError,pvzOnError:showError,
 monitorRunDependencies:left=>{statusText.textContent=left?'正在准备资源与存档…':'加载完成';startupPhase=statusText.textContent},
 preRun:[function(){Module.FS.mkdir('/persist');Module.addRunDependency('savedata');preparePersistentFiles().catch(error=>{Module.pvzStorageError=true;showError('存档准备失败，未清除原有存档：'+error.message)}).finally(()=>Module.removeRunDependency('savedata'))}],
 onRuntimeInitialized:()=>{runtimeReady=!Module.pvzStorageError;if(!formEdited)fillPreferences({...readPreferences(),...loadNativeSettings()});document.getElementById('progress').hidden=true;statusText.textContent='准备就绪';start.disabled=!runtimeReady||!Module.pvzMusic;scheduleResize()}
};
fillPreferences(readPreferences());
form.addEventListener('input',()=>{formEdited=true;updateControls()});form.addEventListener('change',()=>{formEdited=true;updateControls()});
new ResizeObserver(scheduleResize).observe(stage);
form.addEventListener('submit',async event=>{
 event.preventDefault();if(!runtimeReady||running||rewardBusy)return;
 localSaveStorage.requestPersistence().then(persistent=>diagnostics?.record('persistent-storage',JSON.stringify({granted:persistent})));
 const p=preferences();fps.value=p.targetFps;start.disabled=true;
 if(p.unlockAllLevels&&!unlockAuthorized){
  // Unlock WebAudio inside this gesture even if the account check awaits I/O.
  const audio=Module.pvzMusic.unlock();audio.catch(()=>{});
  try{await authorize();unlockAuthorized=true}catch(error){unlockAll.checked=false;rewardStatus.textContent=error.message||String(error);start.disabled=false;return}
 }
 diagnostics?.start();
 try{
  if(p.fullscreen)void setBrowserFullscreen(true);
  const audio=Module.pvzMusic.unlock();
  await startupDeadline(Promise.all([audio,textInputReady]),'初始化音频与输入');
  document.documentElement.classList.add('playing');document.body.classList.add('playing');window.scrollTo(0,0);fitCanvas();
  await synchronizeProgress();
  await startupDeadline(saveSettings(p),'保存启动设置');
  running=true;if(!webConfig.bypassBilibiliChecks)void import('./rewards.js').then(m=>m.setToyPlaying(true)).then(scheduleSettledResize);lastWidth=Module.pvzViewport.pixelWidth;lastHeight=Module.pvzViewport.pixelHeight;stage.classList.add('running');
  for(const input of form.elements)input.disabled=true;
  fitCanvas();canvas.focus({preventScroll:true});scheduleSettledResize();startFps();setStartupPhase('初始化窗口与图形');
  startupMonitor?.stop();
  const {createStartupMonitor}=await startupToolsReady;
  const label=document.getElementById('startup-status');label.hidden=false;
  startupMonitor=createStartupMonitor({
   readState:()=>({loaded:!!Module._pvz_web_loading_complete?.(),updates:Module._pvz_web_updates?.()||0,draws:Module._pvz_web_draws?.()||0}),
   onProgress:(phase,elapsed)=>{label.textContent=phase+'… '+Math.floor(elapsed/1000)+' 秒'},
   onReady:()=>{label.hidden=true;setStartupPhase('游戏运行')},onError:showError
  });
  startupMonitor.setPhase(startupPhase);startupMonitor.start();
  // Give the host a paint before synchronous Wasm initialization begins.
  await new Promise(resolve=>requestAnimationFrame(()=>setTimeout(resolve,0)));
  Module.callMain([]);
 }catch(error){document.documentElement.classList.remove('playing');document.body.classList.remove('playing');showError(error);start.disabled=false}
});
window.addEventListener('error',event=>showError(event.error||event.message));window.addEventListener('unhandledrejection',event=>showError(event.reason));
async function boot(){
 const config=window.PVZGraphicsConfig||{webgpu:false};
 const {supportsMemory64,supportsSimd128,memoryModels,selectMemoryModel,runtimeStem}=await import('./runtime-selection.js');
 const memorySupported=supportsMemory64(),simdSupported=supportsSimd128(),models=memoryModels(config,memorySupported,simdSupported);
 Module.pvzSimdSupported=simdSupported;
 let savedMemory=null;try{savedMemory=localStorage.getItem('pvz_wasm_memory_override')}catch{}
 const memoryModel=selectMemoryModel(models,savedMemory);
 Module.pvzMemoryModel=memoryModel;
 const memoryDropdown=document.getElementById('memory-model');
 document.getElementById('memory-field').hidden=false;
 memoryDropdown.replaceChildren(...models.map(model=>new Option(model==='wasm32'?'32 位':'64 位（Memory64，优先）',model)));
 memoryDropdown.value=memoryModel;memoryDropdown.disabled=models.length<2;
 // An old automatic wasm32 selection is not a manual override.
 const switchRuntime=async(key,value)=>{
  try{
   if(runtimeReady)await saveSettings(preferences());
   localStorage.setItem(key,value);localStorage.setItem(storageKey,JSON.stringify(preferences()));
   location.reload();
  }catch(error){showError('切换运行时前保存设置失败，未重新加载：'+error.message)}
 };
 memoryDropdown.onchange=()=>switchRuntime('pvz_wasm_memory_override',memoryDropdown.value);
 document.getElementById('memory-info').textContent=models.length>1
  ?'已检测到 Memory64，默认优先 64 位；仍可手动选择 32 位。切换会重新加载，设置和存档共用。'
  :config.simd128&&!simdSupported?'未检测到 SIMD128，使用 32 位 WebGL 2 兼容版本。':!memorySupported?'当前浏览器不支持 Memory64，使用 32 位。':config.memory64?'此包仅包含 Memory64 诊断版本。':'此包仅包含 32 位版本。';
 if(config.version){document.title='pvz_perf · 网页 v'+config.version;document.getElementById('web-version').textContent='网页 v'+config.version}
 const dropdown=document.getElementById('graphics-backend');
 document.getElementById('graphics-field').hidden=false;
 dropdown.replaceChildren(new Option('正在检测图形接口…',''));dropdown.disabled=true;
 const {detectGraphics,capabilityText,prepareWebGLContext}=await import('./graphics.js');
 const capabilities=await detectGraphics(navigator.gpu,{webgpu:config.webgpu&&(!config.simd128||simdSupported),webgl:!config.webgpu||config.fallback,gameCanvas:canvas});
 document.getElementById('graphics-capabilities').textContent=capabilityText(capabilities);
 Module.pvzGraphicsCapabilities=capabilities;
 const available=[['webgpu','WebGPU'],['webgl','WebGL 2']].filter(([name])=>capabilities[name]&&!(name==='webgpu'&&config.webgpuMemory64Only&&memoryModel!=='wasm64'));
 if(!available.length){
  dropdown.replaceChildren(new Option('无可用图形接口',''));
  throw Error(config.fallback?'当前浏览器的 WebGPU 和 WebGL 2 都无法运行本游戏。请查看下方检测结果，或换用其他浏览器。':'此包提供的图形接口无法运行本游戏。请查看下方检测结果。');
 }
 // Preferences cannot make an unavailable API selectable. Reset stale values
 // to auto so browser upgrades can use a newly available backend next time.
 let saved='auto';try{saved=localStorage.getItem('pvz_graphics_backend')||'auto'}catch{}
 const mode=saved==='auto'||available.some(([name])=>name===saved)?saved:'auto';
 if(mode!==saved)try{localStorage.setItem('pvz_graphics_backend',mode)}catch{}
 const backend=mode==='auto'?available[0][0]:mode;
 dropdown.replaceChildren(...(available.length>1?[new Option('自动（优先 WebGPU）','auto')]:[]),...available.map(([name,label])=>new Option(label,name)));
 dropdown.value=available.length>1?mode:backend;dropdown.disabled=available.length<2;
 dropdown.onchange=()=>switchRuntime('pvz_graphics_backend',dropdown.value);
 document.getElementById('graphics-info').textContent='当前使用 '+(backend==='webgpu'?'WebGPU':'WebGL 2')+'；切换接口会重新加载设置页，存档保留。';
 // Reuse the validated browser context; SDL/EGL must not request another one.
 if(backend==='webgl')Module.preinitializedWebGLContext=prepareWebGLContext(canvas);
 Module.pvzSelectedBackend=backend;
 const stem=runtimeStem(config,backend,memoryModel);
 Module.pvzRuntimeStem=stem;
 const response=await fetch(webAsset(stem+'.wasm.gz'));if(!response.ok)throw Error('Wasm 下载失败：'+response.status);
 const packed=new Uint8Array(await response.arrayBuffer());
 const binary=packed[0]===31&&packed[1]===139?await new Response(new Blob([packed]).stream().pipeThrough(new DecompressionStream('gzip'))).arrayBuffer():packed.buffer;
 Module.instantiateWasm=(imports,receive)=>{WebAssembly.instantiate(binary,imports).then(result=>{Module.pvzMemory=Object.values(result.instance.exports).find(value=>value instanceof WebAssembly.Memory)||Object.values(imports).flatMap(Object.values).find(value=>value instanceof WebAssembly.Memory);delete Module.instantiateWasm;receive(result.instance)}).catch(showError);return {}};
 const script=document.createElement('script');script.src=webAsset(stem+'.js');script.onerror=()=>showError('无法加载游戏 JavaScript');document.body.appendChild(script);
}

function webAsset(name){return './'+(window.PVZAssetNames?.[name]??name)}
window.PVZLauncher={viewportFor,normalizePreferences,preferences,fitCanvas,pointerPosition};
if(!fixedMobileRate)measureRefreshRate().catch(()=>updateControls());
const textInputReady=import('./text-input.js').then(m=>{Module.pvzTextInput=m.createTextInput()});
startupDeadline(Promise.all([diagnosticsReady,startupToolsReady,textInputReady,saveToolsReady,lineupToolsReady,import('./audio/music-engine.js').then(m=>m.prepareMusic()).then(audio=>{Module.pvzMusic=audio;audio.onWarning=message=>{const label=document.getElementById('audio-warning');label.hidden=!message;label.title=message;label.textContent=message?'音乐已暂时停用，音效和游戏可继续。'+(audio.compiled?'正常退出后重新开始可重试。 ':'刷新页面后可重试。 ')+message.split('\n',1)[0]:''};if(runtimeReady)start.disabled=false}),boot()]),"加载游戏资源",120000).catch(showError);
