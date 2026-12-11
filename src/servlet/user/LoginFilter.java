package servlet.user;

import java.io.IOException;

import javax.servlet.Filter;
import javax.servlet.FilterChain;
import javax.servlet.FilterConfig;
import javax.servlet.ServletException;
import javax.servlet.ServletRequest;
import javax.servlet.ServletResponse;
import javax.servlet.annotation.WebFilter;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import javax.servlet.http.HttpSession;

/**
 * 登录鉴权过滤器：拦截所有 /fs/* 与 /app/* 业务请求，
 * 未登录返回 401，前端据此跳回登录页。
 */
@WebFilter(urlPatterns = "/*")
public class LoginFilter implements Filter {

    /**
     * 无需登录即可访问的路径前缀。
     * /user_list 是登录页必需的接口（仿 GDM 登录界面会平铺所有可登录账号），
     * 因此保留在白名单；抵御撞库靠登录失败计数与延迟，而不是隐藏用户名。
     */
    private static final String[] WHITE = {
            "/index.jsp", "/error.jsp", "/static/",
            "/user_login", "/user_register", "/user_reset", "/user_list", "/favicon"
    };

    @Override
    public void doFilter(ServletRequest req, ServletResponse resp, FilterChain chain)
            throws IOException, ServletException {
        HttpServletRequest request = (HttpServletRequest) req;
        HttpServletResponse response = (HttpServletResponse) resp;
        String path = request.getRequestURI().substring(request.getContextPath().length());

        // 页面本身不缓存：避免浏览器一直跑旧版前端脚本（例如残留的弹窗逻辑）
        if (path.endsWith(".jsp") || path.endsWith(".html") || path.endsWith("/")) {
            response.setHeader("Cache-Control", "no-store, no-cache, must-revalidate");
            response.setHeader("Pragma", "no-cache");
        }

        // 访问根路径时跳转登录页
        if (path.equals("/") || path.equals("")) {
            response.sendRedirect(request.getContextPath() + "/index.jsp");
            return;
        }
        // 桌面页必须已登录：直接敲 desktop.html 的请求回登录页，避免绕过登录看到桌面
        if (path.equals("/desktop.html")) {
            Integer deskUid = (Integer) request.getSession().getAttribute("userId");
            if (deskUid == null) {
                response.sendRedirect(request.getContextPath() + "/index.jsp");
                return;
            }
            chain.doFilter(req, resp);
            return;
        }
        // 白名单直接放行
        for (String w : WHITE) {
            if (path.startsWith(w)) { chain.doFilter(req, resp); return; }
        }
        // /run_session：仅登录用户或本机回环（终端引擎内部调用）可用
        if (path.equals("/run_session")) {
            Integer uid = (Integer) request.getSession().getAttribute("userId");
            String tok = request.getHeader("X-CloudDesk-Internal");
            boolean internal = tok != null && tok.equals(shell.CmdDev.INTERNAL_TOKEN);
            if (uid != null || internal) { chain.doFilter(req, resp); return; }
            response.setStatus(401);
            response.setContentType("application/json;charset=UTF-8");
            response.getWriter().write("{\"ok\":false,\"msg\":\"未登录\"}");
            return;
        }

        // user_logout 无需校验（只是销毁会话）
        if (path.equals("/user_logout")) { chain.doFilter(req, resp); return; }

        HttpSession session = request.getSession();
        Object userId = session.getAttribute("userId");
        if (userId == null) {
            response.setContentType("application/json;charset=UTF-8");
            response.getWriter().write("{\"ok\":false,\"msg\":\"未登录\"}");
            response.setStatus(401);
            return;
        }
        chain.doFilter(req, resp);
    }
}
