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

/**
 * 全局异常兜底：任何未捕获异常都不再把 SQL / 堆栈回显给浏览器。
 *   - 接口请求（/xxx 且不是页面）→ 返回 {"ok":false,"msg":"服务器内部错误"}
 *   - 页面请求（*.jsp / *.html / /）→ 跳到友好错误页
 * 详细堆栈只写进服务端日志，供调试。
 */
@WebFilter(urlPatterns = "/*")
public class ErrorPageFilter implements Filter {

    @Override
    public void init(FilterConfig cfg) { }

    @Override
    public void doFilter(ServletRequest req, ServletResponse resp, FilterChain chain)
            throws IOException, ServletException {
        HttpServletRequest request = (HttpServletRequest) req;
        HttpServletResponse response = (HttpServletResponse) resp;
        try {
            chain.doFilter(req, resp);
        } catch (Throwable ex) {
            /* 服务端留全量日志 */
            try {
                request.getServletContext().log("[CloudDesk] 未捕获异常: "
                        + request.getMethod() + " " + request.getRequestURI(), ex);
            } catch (Exception ignore) { }

            if (response.isCommitted()) return;   /* 已经输出内容，无法再改 */
            response.reset();
            String path = request.getRequestURI().substring(request.getContextPath().length());
            boolean page = path.endsWith(".jsp") || path.endsWith(".html") || path.equals("/") || path.isEmpty();
            if (page) {
                response.sendRedirect(request.getContextPath() + "/error.jsp");
            } else {
                response.setStatus(500);
                response.setContentType("application/json;charset=UTF-8");
                response.getWriter().write("{\"ok\":false,\"msg\":\"服务器内部错误，请稍后重试\"}");
            }
        }
    }

    @Override
    public void destroy() { }
}
