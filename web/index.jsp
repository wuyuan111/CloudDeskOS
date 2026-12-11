<%@ page contentType="text/html;charset=UTF-8" language="java" %>
<!DOCTYPE html>
<html lang="zh-CN">
<head>
<meta charset="UTF-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<title>CloudDesk OS</title>
<link rel="icon" href="favicon.ico" sizes="any">
<link rel="icon" type="image/svg+xml" href="static/img/logo.svg">
<link rel="apple-touch-icon" href="static/img/logo-192.png">
<link rel="stylesheet" href="static/lib/remixicon.css">
<style>
  :root{ --orange:#e95420; --bg:#2b2b2b; }
  *{margin:0;padding:0;box-sizing:border-box;}
  body{font-family:Ubuntu,-apple-system,"Segoe UI","Microsoft YaHei",sans-serif;
       background:var(--bg);color:#fff;overflow:hidden;}

  /* ================= 开机动画（Logo → GRUB → 圆点） ================= */
  .stage{position:fixed;inset:0;z-index:9000;background:#0d0d0d;display:none;
         align-items:center;justify-content:center;flex-direction:column;}
  .stage.on{display:flex;animation:fadein .4s;}
  @keyframes fadein{from{opacity:0}to{opacity:1}}
  #stageGrub,#stagePly{background:#000;}
  .logo-big{width:110px;height:110px;animation:logoIn .9s cubic-bezier(.2,.8,.2,1) both;}
  .logo-big img{width:100%;height:100%;display:block;filter:drop-shadow(0 10px 24px rgba(233,84,32,.5));}
  @keyframes logoIn{from{opacity:0;transform:scale(.5) rotate(-35deg)}to{opacity:1;transform:scale(1) rotate(0)}}
  .byline{margin-top:26px;font-size:15px;color:#c9c9c9;animation:fadein 1s .4s both;}
  .byline b{color:#fff;}
  .spinner{margin-top:34px;width:24px;height:24px;border-radius:50%;
           border:2px solid rgba(255,255,255,.12);border-top-color:#8a8a8a;
           animation:spin 1s linear infinite;animation-delay:1s;opacity:0;animation-fill-mode:both;}
  @keyframes spin{to{transform:rotate(360deg)}}
  #stageGrub{font-family:Consolas,"Courier New",monospace;color:#d7d7d7;font-size:15px;}
  .grub-title{color:#e6e6e6;font-size:14px;margin-bottom:24px;text-align:center;}
  .grub-box{border:1px solid #cfcfcf;background:#000;min-width:590px;max-width:92vw;}
  .grub-opt{padding:1px 10px;line-height:1.55;cursor:pointer;white-space:pre;}
  .grub-opt.sel{background:#fff;color:#000;}
  .grub-hint{margin-top:16px;font-size:12.5px;color:#bdbdbd;line-height:1.9;text-align:center;}
  .grub-hint b{color:#fff;font-weight:normal;}
  .ply-title{font-size:15px;color:#9a9a9a;margin-bottom:60px;letter-spacing:.5px;}
  .ply-dots{display:flex;gap:14px;height:14px;align-items:center;}
  .ply-dots span{width:11px;height:11px;border-radius:50%;background:var(--orange);
                 animation:dot 1.25s ease-in-out infinite;}
  .ply-dots span:nth-child(2){animation-delay:.12s;} .ply-dots span:nth-child(3){animation-delay:.24s;}
  .ply-dots span:nth-child(4){animation-delay:.36s;} .ply-dots span:nth-child(5){animation-delay:.48s;}
  @keyframes dot{0%,60%,100%{transform:translateY(0);opacity:.35;}30%{transform:translateY(-11px);opacity:1;background:#ff9a6b;}}

  /* ================= 登录界面（Ubuntu GDM 复刻） ================= */
  #login{position:fixed;inset:0;display:flex;flex-direction:column;background:var(--bg);
         opacity:0;pointer-events:none;transition:opacity .5s;}
  #login.show{opacity:1;pointer-events:auto;}

  .topbar{height:36px;width:100%;background:#252525;display:flex;align-items:center;
          padding:0 16px;color:#e2e2e2;position:absolute;top:0;z-index:5;}
  #clock{position:absolute;left:50%;transform:translateX(-50%);font-size:12.5px;color:#ddd;}
  .sysicons{display:flex;gap:15px;align-items:center;color:#ddd;margin-left:auto;}
  .sysicons i{font-size:15px;}

  .center{flex:1;display:flex;flex-direction:column;align-items:center;justify-content:center;}

  /* —— 状态一：用户卡片 —— */
  .user-card{width:336px;height:78px;background:#3a3a3a;border:1px solid rgba(255,255,255,.07);
             border-radius:18px;display:flex;align-items:center;gap:16px;padding:0 20px;cursor:pointer;
             transition:background .15s;box-shadow:0 6px 24px rgba(0,0,0,.25);}
  .user-card:hover{background:#424242;}
  .avatar{width:50px;height:50px;border-radius:50%;flex-shrink:0;background:#4d4d4d;
          display:flex;align-items:center;justify-content:center;}
  .avatar i{font-size:27px;color:#d6d6d6;}
  .uname{font-size:15px;color:#f2f2f2;}
  .user-grid{display:flex;flex-wrap:wrap;gap:14px;justify-content:center;max-width:760px;}
  .user-tile{width:124px;display:flex;flex-direction:column;align-items:center;gap:10px;
             padding:16px 8px 12px;border-radius:16px;cursor:pointer;border:1px solid transparent;
             transition:background .15s,border-color .15s;}
  .user-tile:hover{background:rgba(255,255,255,.08);border-color:rgba(255,255,255,.10);}
  .user-tile .avatar{width:64px;height:64px;border-radius:50%;background:#4d4d4d;
                     display:flex;align-items:center;justify-content:center;}
  .user-tile .avatar i{font-size:34px;color:#d6d6d6;}
  .user-tile .uname{font-size:14px;color:#f2f2f2;max-width:112px;overflow:hidden;
                    text-overflow:ellipsis;white-space:nowrap;}
  .unlisted{margin-top:18px;width:auto;text-align:center;
            font-size:13px;color:#ddd;cursor:pointer;}
  .unlisted:hover{text-decoration:underline;}

  /* —— 状态二：点开后的密码界面（大头像 + 胶囊输入） —— */
  #pwState{display:none;flex-direction:column;align-items:center;}
  .big-avatar{width:96px;height:96px;border-radius:50%;background:#464646;
              display:flex;align-items:center;justify-content:center;margin-bottom:14px;}
  .big-avatar i{font-size:54px;color:#e3e3e3;}
  .pw-name{font-size:14.5px;color:#eee;margin-bottom:22px;}
  .pw-row{display:flex;align-items:center;gap:12px;}
  .pw-back{width:38px;height:38px;border-radius:50%;background:#3a3a3a;border:none;cursor:pointer;
           color:#ccc;font-size:19px;display:flex;align-items:center;justify-content:center;
           transition:background .15s;}
  .pw-back:hover{background:#4a4a4a;}
  .pw-pill{width:236px;height:40px;background:#232323;border:1px solid #5a5a5a;border-radius:20px;
           display:flex;align-items:center;padding:0 14px;gap:8px;transition:border-color .15s, box-shadow .15s;}
  .pw-pill:focus-within{border-color:var(--orange);box-shadow:0 0 0 1px var(--orange);}
  .pw-pill input{flex:1;background:transparent;border:none;outline:none;color:#fff;
                 font-size:13.5px;letter-spacing:2px;}
  .pw-pill input::placeholder{color:#777;letter-spacing:0;}
  .pw-pill i{color:#9a9a9a;cursor:pointer;font-size:15px;}
  .msg{min-height:18px;margin-top:12px;font-size:12.5px;color:#ff9a7b;text-align:center;}

  /* —— 注册 / 重置面板 —— */
  .alt-panel{width:340px;display:none;flex-direction:column;gap:10px;background:#333;border:1px solid #454545;
             border-radius:14px;padding:22px;animation:panelIn .22s ease-out;}
  .alt-panel.show{display:flex;}
  @keyframes panelIn{from{opacity:0;transform:translateY(-6px)}to{opacity:1;transform:translateY(0)}}
  .alt-panel h3{font-size:15px;font-weight:500;margin-bottom:4px;color:#eee;}
  .alt-panel input{width:100%;padding:11px 13px;border-radius:9px;border:1px solid #4f4f4f;
                   background:#262626;color:#fff;font-size:13.5px;outline:none;}
  .alt-panel input:focus{border-color:var(--orange);}
  .alt-panel button{padding:11px;border:none;border-radius:9px;background:var(--orange);color:#fff;
                    font-size:14px;cursor:pointer;}
  .alt-panel button:hover{filter:brightness(1.12);}
  .alt-panel .back{font-size:12px;color:#9a9a9a;cursor:pointer;text-align:center;}
  .alt-panel .back:hover{color:#ddd;}

  /* —— 底部品牌 —— */
  .bottom{position:absolute;bottom:40px;width:100%;display:flex;justify-content:center;align-items:center;gap:13px;}
  .ub-mark{width:42px;height:42px;display:block;filter:drop-shadow(0 4px 12px rgba(233,84,32,.35));}
  .ub-word{font-size:27px;color:#f0f0f0;font-weight:400;letter-spacing:.5px;}

  /* —— 右下角辅助功能 —— */
  .a11y{position:absolute;bottom:26px;right:26px;width:40px;height:40px;border-radius:50%;
        background:#3a3a3a;display:flex;align-items:center;justify-content:center;color:#ddd;
        cursor:pointer;border:none;transition:background .15s;}
  .a11y:hover{background:#4a4a4a;}
  .a11y i{font-size:19px;}
  #a11yPanel{position:absolute;right:24px;bottom:78px;width:304px;background:#2f2f2f;
             border:1px solid rgba(255,255,255,.08);border-radius:14px;padding:10px;
             display:none;grid-template-columns:1fr 1fr;gap:7px;
             box-shadow:0 14px 40px rgba(0,0,0,.45);z-index:8;}
  #a11yPanel.on{display:grid;animation:panelIn .16s ease-out;}
  .a11y-item{display:flex;align-items:center;gap:9px;background:#3a3a3a;border-radius:9px;
             padding:10px 11px;font-size:12.5px;color:#eee;cursor:pointer;border:none;
             text-align:left;width:100%;font-family:inherit;}
  .a11y-item:hover{background:#454545;}
  .a11y-item i{font-size:16px;color:#cfcfcf;}
  .a11y-item.on{outline:1.5px solid var(--orange);}

  #toast{position:fixed;left:50%;bottom:120px;transform:translateX(-50%);background:#3a3a3a;
         color:#eee;font-size:12.5px;padding:8px 18px;border-radius:16px;opacity:0;
         transition:opacity .25s;pointer-events:none;z-index:99;}
  #toast.on{opacity:1;}

  /* 高对比度（真实生效） */
  body.hc{background:#000;}
  body.hc .topbar{background:#000;border-bottom:1px solid #fff;}
  body.hc .user-card{background:#000;border:2px solid #fff;}
  body.hc .user-card:hover{background:#111;}
  body.hc .pw-pill{background:#000;border:2px solid #fff;}
  body.hc .bottom .ub-word, body.hc .unlisted, body.hc #clock{color:#fff;}

  /* ================= 虚拟机列表（VMware 风格「我的电脑」） ================= */
  #stageVm{background:#eceef1;align-items:stretch;justify-content:flex-start;color:#2b2b2b;}
  .vm-win{flex:1;display:flex;flex-direction:column;background:#fff;}
  .vm-tabs{display:flex;align-items:flex-end;gap:2px;background:#dfe3e8;padding:8px 10px 0;height:44px;}
  .vm-tab{display:flex;align-items:center;gap:7px;padding:7px 16px;font-size:12.5px;color:#4a4a4a;
          background:#cfd5dc;border-radius:5px 5px 0 0;cursor:pointer;}
  .vm-tab.on{background:#fff;color:#1b5fbf;font-weight:600;}
  .vm-tab i{font-size:14px;}
  .vm-head{display:flex;align-items:center;gap:10px;padding:18px 22px 12px;font-size:19px;color:#1b5fbf;}
  .vm-head i{font-size:22px;}
  .vm-table{margin:0 22px;border:1px solid #e1e4e8;}
  .vm-th,.vm-row{display:grid;grid-template-columns:1fr 180px 140px;align-items:center;}
  .vm-th{background:#f5f6f8;font-size:12px;color:#6a6a6a;padding:7px 14px;border-bottom:1px solid #e1e4e8;}
  .vm-row{padding:13px 14px;font-size:13.5px;border-bottom:1px solid #eef0f3;cursor:pointer;}
  .vm-row:last-child{border-bottom:none;}
  .vm-row:hover{background:#f2f7ff;}
  .vm-row.sel{background:#e6f0ff;}
  .vm-name{display:flex;align-items:center;gap:10px;}
  .vm-name i{font-size:20px;color:#5a6b7c;}
  .vm-st{color:#6a6a6a;font-size:12.5px;}
  .vm-btn{display:inline-flex;align-items:center;gap:5px;padding:5px 12px;border:1px solid #c9d2dc;
          background:#fff;border-radius:3px;font-size:12.5px;color:#1b5fbf;cursor:pointer;font-family:inherit;}
  .vm-btn:hover{background:#1b5fbf;color:#fff;border-color:#1b5fbf;}
  .vm-foot{margin:14px 22px;font-size:12px;color:#8a8f96;}

  .vmback{position:absolute;left:26px;bottom:26px;font-size:12.5px;color:#c9c9c9;cursor:pointer;
          display:flex;align-items:center;gap:5px;z-index:5;}
  .vmback:hover{color:#fff;text-decoration:underline;}
</style>
</head>
<body>

<!-- 阶段零：虚拟机列表（选择进入哪个系统） -->
<div class="stage on" id="stageVm">
  <div class="vm-win">
    <div class="vm-tabs">
      <div class="vm-tab"><i class="ri-home-4-line"></i>主页</div>
      <div class="vm-tab on"><i class="ri-computer-line"></i>我的电脑</div>
    </div>
    <div class="vm-head"><i class="ri-computer-fill"></i><span>我的电脑</span></div>
    <div class="vm-table">
      <div class="vm-th"><span>名称</span><span>状态</span><span>操作</span></div>
      <div class="vm-row" onclick="vmSelect(this)" ondblclick="powerOnWindow('cloudos', this)">
        <span class="vm-name"><i class="ri-cloud-fill"></i>CloudOS 64-bit</span>
        <span class="vm-st">已关机</span>
        <span><button class="vm-btn" onclick="event.stopPropagation();powerOnWindow('cloudos', this.closest('.vm-row'))"><i class="ri-play-fill"></i>开机</button></span>
      </div>
    </div>
    <div class="vm-foot">双击 CloudOS 或点击「开机」进入系统；在系统里点右上角电源 →「关机」会回到此列表。</div>
  </div>
</div>

<!-- 阶段一：品牌 Logo -->
<div class="stage" id="stageLogo">
  <div class="logo-big"><img src="static/img/logo.svg" alt="CloudDesk OS"></div>
  <div class="byline">by <b>CloudDesk Lab</b></div>
  <div class="spinner"></div>
</div>

<!-- 阶段二：GRUB -->
<div class="stage" id="stageGrub">
  <div class="grub-title">GNU GRUB  2.14 版</div>
  <div class="grub-box" id="grubBox">
    <div class="grub-opt sel">CloudDesk OS</div>
    <div class="grub-opt">Advanced options for CloudDesk OS</div>
    <div class="grub-opt">Memory test (memtest86+x64)</div>
    <div class="grub-opt">Memory test (memtest86+x64, serial console)</div>
    <div class="grub-opt">&nbsp;</div>
  </div>
  <div class="grub-hint">
    使用 ↑ 键和 ↓ 键选择要启动的项。<br>
    按 enter 引导选定的操作系统，按 e 在引导之前编辑命令，按 c<br>
    进入命令行。<br>
    高亮显示的启动项将在 <b id="grubCd">5</b> 秒后自动执行。
  </div>
</div>

<!-- 阶段三：Plymouth -->
<div class="stage" id="stagePly">
  <div class="ply-title">CloudDesk OS</div>
  <div class="ply-dots"><span></span><span></span><span></span><span></span><span></span></div>
</div>


<!-- 登录 -->
<div id="login">
  <div class="topbar">
    <span id="clock"></span>
    <span class="sysicons">
      <i class="ri-wifi-line"></i>
      <i class="ri-volume-up-line"></i>
      <i class="ri-shut-down-line" style="cursor:pointer" onclick="location.reload()"></i>
    </span>
  </div>

  <div class="center" id="center">
    <!-- 状态一：卡片 -->
    <div id="cardState">
      <div class="user-grid" id="userGrid"></div>
      <div class="unlisted" id="unlisted" onclick="showAlt('reg')">未列出？</div>
    </div>

    <!-- 状态二：密码 -->
    <div id="pwState">
      <div class="big-avatar"><i class="ri-user-line"></i></div>
      <div class="pw-name" id="pwName">admin</div>
      <div class="pw-row">
        <button class="pw-back" onclick="hidePw()" title="返回"><i class="ri-arrow-left-s-line"></i></button>
        <div class="pw-pill">
          <input id="loginPwd" type="password" placeholder="密码" autocomplete="current-password">
          <i class="ri-eye-line" id="pwEye" title="显示密码"></i>
        </div>
      </div>
      <div class="msg" id="msg"></div>
    </div>

    <!-- 注册 -->
    <div class="alt-panel" id="regPanel">
      <h3>注册新用户</h3>
      <input id="regName" placeholder="用户名（3位以上）">
      <input id="regPwd" type="password" placeholder="密码（3位以上）">
      <input id="regPwd2" type="password" placeholder="确认密码">
      <button onclick="doRegister()">注册</button>
      <div class="back" onclick="showAlt('reset')">忘记密码？重置 →</div>
      <div class="back" onclick="showAlt(false)">← 返回登录</div>
    </div>

    <!-- 重置 -->
    <div class="alt-panel" id="resetPanel">
      <h3>重置密码（需原密码）</h3>
      <input id="resetName" placeholder="用户名">
      <input id="resetOld" type="password" placeholder="原密码">
      <input id="resetPwd" type="password" placeholder="新密码（3位以上）">
      <button onclick="doReset()">重置</button>
      <div class="back" onclick="showAlt(false)">← 返回登录</div>
    </div>
  </div>

  <div class="bottom">
    <img class="ub-mark" src="static/img/logo.svg" alt="">
    <span class="ub-word">CloudDesk OS</span>
  </div>

  <button class="a11y" onclick="toggleA11y(event)" title="辅助功能"><i class="ri-ubuntu-line"></i></button>
  <div id="a11yPanel">
    <button class="a11y-item" onclick="toggleHC(this)"><i class="ri-contrast-drop-2-line"></i>高对比度</button>
    <button class="a11y-item" onclick="demoToggle(this,'缩放')"><i class="ri-zoom-in-line"></i>缩放</button>
    <button class="a11y-item" onclick="toggleBig(this)"><i class="ri-font-size"></i>大号文本</button>
    <button class="a11y-item" onclick="demoToggle(this,'屏幕阅读器')"><i class="ri-eye-line"></i>屏幕阅读器</button>
    <button class="a11y-item" onclick="demoToggle(this,'屏幕键盘')"><i class="ri-keyboard-line"></i>屏幕键盘</button>
    <button class="a11y-item" onclick="demoToggle(this,'视觉响铃')"><i class="ri-notification-3-line"></i>视觉响铃</button>
    <button class="a11y-item" onclick="demoToggle(this,'粘滞键')"><i class="ri-attachment-line"></i>粘滞键</button>
    <button class="a11y-item" onclick="demoToggle(this,'慢速键')"><i class="ri-timer-line"></i>慢速键</button>
    <button class="a11y-item" onclick="demoToggle(this,'回弹键')"><i class="ri-refresh-line"></i>回弹键</button>
    <button class="a11y-item" onclick="demoToggle(this,'鼠标按键')"><i class="ri-mouse-line"></i>鼠标按键</button>
  </div>

  <div id="toast"></div>

  <div class="vmback" onclick="backToVm()"><i class="ri-arrow-left-s-line"></i>返回虚拟机列表</div>
</div>


<script>
/* ================= 开机动画 ================= */
let booted = false;
function nextStage(id){
  document.querySelectorAll(".stage").forEach(s=>s.classList.remove("on"));
  document.getElementById(id).classList.add("on");
}
function startGrub(){
  nextStage("stageGrub");
  let cd = 5, chosen = 0;
  const opts = [...document.querySelectorAll("#grubBox .grub-opt")].filter(o=>o.textContent.trim());
  const grubCd = document.getElementById("grubCd");
  const enterPly = ()=>{
    clearInterval(timer);
    document.removeEventListener("keydown", onKey, true);
    nextStage("stagePly");
    setTimeout(showLogin, 1900);
  };
  const timer = setInterval(()=>{ cd--; if(grubCd) grubCd.textContent = cd; if(cd<=0) enterPly(); }, 1000);
  function onKey(e){
    if(e.key==="ArrowUp"||e.key==="ArrowDown"){
      e.preventDefault();
      chosen = (chosen + (e.key==="ArrowUp"?-1:1) + opts.length) % opts.length;
      opts.forEach((o,i)=>o.classList.toggle("sel", i===chosen));
    } else if(e.key==="Enter"){ e.preventDefault(); enterPly(); }
  }
  document.addEventListener("keydown", onKey, true);
  opts.forEach(o=>o.onclick = enterPly);
}
function showLogin(){
  if(booted) return;
  booted = true;
  document.querySelectorAll(".stage").forEach(s=>{ s.style.transition="opacity .6s"; s.style.opacity=0; });
  document.getElementById("login").classList.add("show");
  setTimeout(()=>document.querySelectorAll(".stage").forEach(s=>s.remove()), 650);
}
/* ================= 虚拟机列表：选择进入哪个系统 ================= */
let SYS = "cloudos";
function vmSelect(row){
  document.querySelectorAll("#stageVm .vm-row").forEach(r=>r.classList.remove("sel"));
  row.classList.add("sel");
}
function powerOn(sys, row){
  SYS = "cloudos";
  if(row){ const st = row.querySelector(".vm-st"); if(st) st.textContent = "正在开机…"; }
  setTimeout(()=>{
    document.querySelectorAll(".stage").forEach(s=>s.classList.remove("on"));
    nextStage("stageLogo");
    setTimeout(startGrub, 1500);
  }, row ? 500 : 0);
}
/* 开机：直接在当前窗口进入开机流程；关机后自动回到虚拟机列表 */
function powerOnWindow(sys, row){
  powerOn(sys, row);
}
function backToVm(){ location.href = "index.jsp"; }
/* ================= 顶部时钟 ================= */
function tick(){
  const n = new Date();
  document.getElementById("clock").textContent =
    (n.getMonth()+1)+"月"+n.getDate()+"日  "+String(n.getHours()).padStart(2,"0")+":"+String(n.getMinutes()).padStart(2,"0");
}
setInterval(tick,1000); tick();

/* ================= 小提示 ================= */
let toastTimer = null;
function showTip(t){
  const el = document.getElementById("toast");
  el.textContent = t; el.classList.add("on");
  clearTimeout(toastTimer);
  toastTimer = setTimeout(()=>el.classList.remove("on"), 1800);
}

/* ================= 卡片 ⇄ 密码状态 ================= */
function showPw(){
  document.getElementById("cardState").style.display = "none";
  document.getElementById("regPanel").classList.remove("show");
  document.getElementById("resetPanel").classList.remove("show");
  document.getElementById("msg").textContent = "";
  document.getElementById("pwState").style.display = "flex";
  document.getElementById("pwName").textContent = currentUser;
  setTimeout(()=>document.getElementById("loginPwd").focus(), 60);
}
function hidePw(){
  document.getElementById("pwState").style.display = "none";
  document.getElementById("cardState").style.display = "block";
  document.getElementById("loginPwd").value = "";
  document.getElementById("msg").textContent = "";
}
function showAlt(which){
  const back = !which;
  document.getElementById("cardState").style.display = back ? "block" : "none";
  document.getElementById("pwState").style.display = "none";
  document.getElementById("regPanel").classList.toggle("show", which==="reg");
  document.getElementById("resetPanel").classList.toggle("show", which==="reset");
  if(back) document.getElementById("msg").textContent = "";
}
function show(m){ document.getElementById("msg").textContent = m; }
/* 错误提示不做永久残留：开始输入/聚焦密码框立即清除，6 秒后也会自动淡出 */
document.getElementById("loginPwd").addEventListener("input", ()=>{
  const m = document.getElementById("msg");
  if(m.textContent) m.textContent = "";
  clearTimeout(window.__msgTimer);
});
document.getElementById("loginPwd").addEventListener("focus", ()=>{
  const m = document.getElementById("msg");
  if(m.textContent) m.textContent = "";
  clearTimeout(window.__msgTimer);
});
function req(url,body){
  return fetch(url,{method:"POST",headers:{"Content-Type":"application/x-www-form-urlencoded;charset=UTF-8"},body}).then(r=>r.json());
}
function doLogin(inp, msgEl){
  const el = inp || document.getElementById("loginPwd");
  const m = msgEl || document.getElementById("msg");
  const pwd = el.value;
  if(!pwd){ m.textContent = "请输入密码"; return; }
  req("user_login","username="+encodeURIComponent(currentUser)+"&password="+encodeURIComponent(pwd)).then(d=>{
    if(d.ok){
      try{ localStorage.setItem("cd_last_user", currentUser); }catch(e){}
      location.href = "desktop.html?v=" + Date.now();
    }
    else {
      m.textContent = d.msg;
      clearTimeout(window.__msgTimer);
      window.__msgTimer = setTimeout(()=>{ if(m.textContent === d.msg) m.textContent = ""; }, 6000);
    }
  }).catch(()=> m.textContent = "网络错误");
}
function doRegister(){
  const name=document.getElementById("regName").value.trim();
  const pwd=document.getElementById("regPwd").value, pwd2=document.getElementById("regPwd2").value;
  if(pwd!==pwd2) return show("两次密码不一致");
  req("user_register","username="+encodeURIComponent(name)+"&password="+encodeURIComponent(pwd)).then(d=>{
    if(d.ok){ currentUser=name; renderUserTiles(); showAlt(false); showTip("注册成功，请输入密码登录"); }
    else showTip(d.msg);
  }).catch(()=>showTip("网络错误"));
}
function doReset(){
  const name=document.getElementById("resetName").value.trim(), pwd=document.getElementById("resetPwd").value;
  const oldpwd=document.getElementById("resetOld").value;
  if(!name||!oldpwd||!pwd) return showTip("请输入用户名、原密码和新密码");
  req("user_reset","username="+encodeURIComponent(name)+"&oldpwd="+encodeURIComponent(oldpwd)+"&newpwd="+encodeURIComponent(pwd)).then(d=>{
    if(d.ok){ showAlt(false); showTip(d.msg); }
    else showTip(d.msg);
  }).catch(()=>showTip("网络错误"));
}

/* 密码可见性 */
document.getElementById("pwEye").addEventListener("click", ()=>{
  const inp = document.getElementById("loginPwd");
  const eye = document.getElementById("pwEye");
  inp.type = inp.type==="password" ? "text" : "password";
  eye.className = inp.type==="password" ? "ri-eye-line" : "ri-eye-off-line";
  inp.focus();
});

/* ================= 辅助功能面板 ================= */
function toggleA11y(e){
  e.stopPropagation();
  document.getElementById("a11yPanel").classList.toggle("on");
}
document.addEventListener("click", e=>{
  const p = document.getElementById("a11yPanel");
  if(p && p.classList.contains("on") && !e.target.closest("#a11yPanel") && !e.target.closest(".a11y"))
    p.classList.remove("on");
});
function toggleHC(btn){
  document.body.classList.toggle("hc");
  const on = document.body.classList.contains("hc");
  btn.classList.toggle("on", on);
  showTip(on ? "高对比度已开启" : "高对比度已关闭");
}
function toggleBig(btn){
  const on = document.body.style.zoom !== "1.12";
  document.body.style.zoom = on ? "1.12" : "";
  btn.classList.toggle("on", on);
  showTip(on ? "大号文本已开启" : "大号文本已关闭");
}
function demoToggle(btn, name){
  btn.classList.toggle("on");
  showTip(name + (btn.classList.contains("on") ? "已开启（演示）" : "已关闭"));
}

/* 记住最近登录的用户名；登录页平铺所有账号（与真实 GDM 一致） */
let currentUser = "admin";
try { const last = localStorage.getItem("cd_last_user"); if(last) currentUser = last; } catch(e){}

async function renderUserTiles(){
  const box = document.getElementById("userGrid");
  if(!box) return;
  let users = [];
  try{
    const r = await fetch("user_list").then(x => x.json());
    if(r && r.ok && Array.isArray(r.users)) users = r.users;
  }catch(e){}
  if(!users.length) users = [currentUser];
  if(!users.includes(currentUser)) currentUser = users[0];
  box.innerHTML = "";
  users.forEach(function(u){
    var t = document.createElement("div");
    t.className = "user-tile";
    var av = document.createElement("div");
    av.className = "avatar";
    av.innerHTML = '<i class="ri-user-line"></i>';
    var nm = document.createElement("span");
    nm.className = "uname";
    nm.textContent = u;
    t.appendChild(av);
    t.appendChild(nm);
    t.addEventListener("click", function(){ pickUser(u); });
    box.appendChild(t);
  });
}
function pickUser(name){
  currentUser = name;
  showPw();
}
renderUserTiles();

document.addEventListener("keydown",e=>{
  if(e.key!=="Enter") return;
  if(!booted) return;   /* 开机动画期间按 Enter 是跳过 GRUB，不能顺带进入密码界面 */
  if(document.getElementById("pwState").style.display==="flex") doLogin();
  else if(document.getElementById("regPanel").classList.contains("show")) doRegister();
  else if(document.getElementById("resetPanel").classList.contains("show")) doReset();
  else if(document.getElementById("cardState").style.display!=="none") showPw();
});

/* 被虚拟机列表用新窗口打开时（index.jsp?sys=ubuntu|win），跳过列表直接开机 */
const AUTO_SYS = /[?&]sys=cloudos\b/.test(location.search);
const DIRECT_LOGIN = /[?&]login=1\b/.test(location.search);
if(AUTO_SYS){
  document.getElementById("stageVm").classList.remove("on");
  powerOn("cloudos", null);
} else if(DIRECT_LOGIN){
  /* 注销后回到登录界面：跳过开机动画 */
  showLogin();
}
</script>
</body>
</html>
