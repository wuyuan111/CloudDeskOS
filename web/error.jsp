<%@ page contentType="text/html;charset=UTF-8" language="java" isErrorPage="true" %>
<!DOCTYPE html>
<html lang="zh-CN">
<head>
<meta charset="UTF-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<title>出错了 · CloudDesk OS</title>
<link rel="icon" href="favicon.ico" sizes="any">
<link rel="icon" type="image/svg+xml" href="static/img/logo.svg">
<link rel="stylesheet" href="static/lib/remixicon.css">
<style>
  *{margin:0;padding:0;box-sizing:border-box;}
  body{
    height:100vh;display:flex;align-items:center;justify-content:center;
    font-family:-apple-system,"Segoe UI","Microsoft YaHei",sans-serif;
    background:linear-gradient(135deg,#0b1e3a 0%,#123a63 45%,#1a6e8c 100%);
    color:#fff;overflow:hidden;position:relative;
  }
  .blob{position:absolute;border-radius:50%;filter:blur(70px);opacity:.5;}
  .b1{width:400px;height:400px;background:#0a84ff;top:-120px;left:-90px;}
  .b2{width:360px;height:360px;background:#7c5cff;bottom:-130px;right:-70px;}
  .card{
    position:relative;z-index:2;width:420px;text-align:center;
    background:rgba(255,255,255,.12);
    backdrop-filter:blur(26px) saturate(160%);
    border:1px solid rgba(255,255,255,.28);
    border-radius:22px;padding:42px 34px 32px;
    box-shadow:0 24px 70px rgba(0,0,0,.45), inset 0 1px 0 rgba(255,255,255,.35);
  }
  .emoji{font-size:56px;line-height:1;margin-bottom:16px;}
  h1{font-size:22px;font-weight:650;margin-bottom:10px;}
  p{font-size:13px;color:rgba(255,255,255,.75);line-height:1.8;}
  .code{display:inline-block;margin-top:18px;padding:6px 14px;border-radius:8px;
        background:rgba(0,0,0,.22);font-family:Consolas,monospace;font-size:12px;color:#bfe0ff;}
  .btns{margin-top:26px;display:flex;gap:12px;justify-content:center;}
  a{
    text-decoration:none;font-size:14px;padding:11px 22px;border-radius:10px;
    transition:transform .16s,box-shadow .16s;
  }
  .primary{background:linear-gradient(135deg,#0a84ff,#4f9dff);color:#fff;
           box-shadow:0 8px 22px rgba(10,132,255,.45);}
  .ghost{background:rgba(255,255,255,.14);color:#fff;border:1px solid rgba(255,255,255,.3);}
  a:hover{transform:translateY(-2px);}
</style>
</head>
<body>
<div class="blob b1"></div><div class="blob b2"></div>

<div class="card">
  <div class="emoji">🫧</div>
  <h1>这个小意外需要重启一下</h1>
  <p>操作没有完成，系统已经把它记录下来了。<br>刷新页面或回到桌面重试即可。</p>
  <div class="code">SYSTEM · SOFT RECOVERABLE ERROR</div>
  <div class="btns">
    <a class="primary" href="javascript:history.length>1?history.back():location.href='index.jsp'">
      <i class="ri-arrow-go-back-line"></i> 返回
    </a>
    <a class="ghost" href="index.jsp"><i class="ri-restart-line"></i> 重新登录</a>
  </div>
</div>
</body>
</html>
