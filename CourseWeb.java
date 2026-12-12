import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.sql.*;
import java.util.*;
import java.util.concurrent.Executors;

public final class CourseWeb {
    private static final String URL = System.getenv().getOrDefault(
        "LAB_DB_URL", "jdbc:opengauss://192.168.100.31:26000/codex_courseweb");
    private static final String USER = System.getenv().getOrDefault("LAB_DB_USER", "codex_web_user");
    private static final String PASSWORD = System.getenv("LAB_DB_PASSWORD");
    private static final String TOKEN = HexFormat.of().formatHex(new SecureRandom().generateSeed(24));
    private static final int MAX_BODY = 4096;

    private static Connection connect() throws SQLException {
        return DriverManager.getConnection(URL, USER, PASSWORD);
    }

    public static void main(String[] args) throws Exception {
        if (PASSWORD == null || PASSWORD.isBlank()) {
            throw new IllegalStateException("Set LAB_DB_PASSWORD in the environment.");
        }
        Class.forName("org.opengauss.Driver");
        try (Connection connection = connect(); Statement statement = connection.createStatement()) {
            connection.setAutoCommit(false);
            String sql = Files.readString(Path.of("schema.sql"));
            for (String command : sql.split(";")) {
                if (!command.isBlank()) statement.execute(command);
            }
            connection.commit();
            System.out.println("Database: " + connection.getMetaData().getDatabaseProductVersion());
        }
        HttpServer server = HttpServer.create(new InetSocketAddress(8080), 0);
        server.createContext("/", CourseWeb::serve);
        server.setExecutor(Executors.newFixedThreadPool(6));
        server.start();
        System.out.println("Course Web listening on 8080");
    }

    private static void serve(HttpExchange exchange) throws IOException {
        try {
            String route = exchange.getRequestURI().getPath();
            String method = exchange.getRequestMethod();
            if ("GET".equals(method) && "/assets/app.css".equals(route)) {
                send(exchange, 200, "text/css", Files.readString(Path.of("assets/app.css")));
            } else if ("GET".equals(method) && "/healthz".equals(route)) {
                try (Connection connection = connect(); Statement statement = connection.createStatement();
                     ResultSet result = statement.executeQuery("SELECT 1")) {
                    if (result.next()) send(exchange, 200, "text/plain", "database=ok\n");
                }
            } else if ("GET".equals(method) && "/".equals(route)) {
                Map<String, String> params = parameters(exchange.getRequestURI().getRawQuery());
                send(exchange, 200, "text/html", page(params.getOrDefault("q", ""), params.get("result")));
            } else if ("POST".equals(method) && Set.of("/enroll", "/grade", "/drop").contains(route)) {
                write(exchange, route);
            } else {
                send(exchange, 404, "text/plain", "页面不存在");
            }
        } catch (IllegalArgumentException ex) {
            send(exchange, 400, "text/plain", "表单输入无效");
        } catch (SQLException ex) {
            if (ex.getSQLState() != null && ex.getSQLState().startsWith("23")) {
                send(exchange, 409, "text/plain", "操作违反数据约束，请检查选课是否重复、学生和课程是否存在。");
            } else {
                System.err.println("SQLState: " + ex.getSQLState());
                send(exchange, 503, "text/plain", "数据库暂不可用，请稍后重试。");
            }
        } finally {
            exchange.close();
        }
    }

    private static void send(HttpExchange exchange, int status, String type, String response)
            throws IOException {
        byte[] bytes = response.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", type + "; charset=UTF-8");
        exchange.getResponseHeaders().set("Cache-Control", "no-store");
        exchange.getResponseHeaders().set("X-Content-Type-Options", "nosniff");
        exchange.getResponseHeaders().set("Content-Security-Policy",
            "default-src 'none'; style-src 'self'; form-action 'self'; frame-ancestors 'none'");
        exchange.sendResponseHeaders(status, bytes.length);
        exchange.getResponseBody().write(bytes);
    }

    private static Map<String, String> parameters(String encoded) {
        Map<String, String> params = new HashMap<>();
        if (encoded == null) return params;
        for (String pair : encoded.split("&")) {
            String[] parts = pair.split("=", 2);
            if (parts.length == 2) {
                params.put(URLDecoder.decode(parts[0], StandardCharsets.UTF_8),
                           URLDecoder.decode(parts[1], StandardCharsets.UTF_8));
            }
        }
        return params;
    }

    private static String html(String value) {
        return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
            .replace("\"", "&quot;").replace("'", "&#39;");
    }

    private static String hidden(String name, String value) {
        return "<input type='hidden' name='" + name + "' value='" + html(value) + "'>";
    }

    private static void write(HttpExchange exchange, String route) throws IOException, SQLException {
        byte[] body = exchange.getRequestBody().readNBytes(MAX_BODY + 1);
        if (body.length > MAX_BODY) {
            send(exchange, 413, "text/plain", "表单过长");
            return;
        }
        var data = parameters(new String(body, StandardCharsets.UTF_8));
        if (!TOKEN.equals(data.get("token"))) {
            send(exchange, 403, "text/plain", "请刷新页面后重试");
            return;
        }
        String student = data.getOrDefault("student", "");
        String course = data.getOrDefault("course", "");
        if (!student.matches("[A-Za-z0-9_-]{1,16}") || !course.matches("[A-Za-z0-9_-]{1,16}")) {
            throw new IllegalArgumentException();
        }
        String sql = switch (route) {
            case "/enroll" -> "INSERT INTO enrollment(student_id,course_id) VALUES (?,?)";
            case "/grade" -> "UPDATE enrollment SET grade=? WHERE student_id=? AND course_id=?";
            case "/drop" -> "DELETE FROM enrollment WHERE student_id=? AND course_id=?";
            default -> throw new IllegalArgumentException();
        };
        try (Connection connection = connect();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            int index = 1;
            if ("/grade".equals(route)) {
                int grade = Integer.parseInt(data.getOrDefault("grade", ""));
                if (grade < 0 || grade > 100) throw new IllegalArgumentException();
                statement.setInt(index++, grade);
            }
            statement.setString(index++, student);
            statement.setString(index, course);
            if (statement.executeUpdate() != 1) {
                send(exchange, 404, "text/plain", "未找到这条选课记录");
                return;
            }
        }
        String action = switch (route) { case "/enroll" -> "enrolled"; case "/grade" -> "graded"; default -> "dropped"; };
        exchange.getResponseHeaders().set("Location", "/?result=" + action);
        exchange.sendResponseHeaders(303, -1);
    }

    private static String options(Connection connection, String sql) throws SQLException {
        StringBuilder html = new StringBuilder();
        try (Statement statement = connection.createStatement(); ResultSet rows = statement.executeQuery(sql)) {
            while (rows.next()) {
                html.append("<option value='").append(html(rows.getString(1))).append("'>")
                    .append(html(rows.getString(1))).append(" · ").append(html(rows.getString(2))).append("</option>");
            }
        }
        return html.toString();
    }

    private static String page(String q, String result) throws SQLException {
        if (q.length() > 80) throw new IllegalArgumentException();
        String flash = switch (result == null ? "" : result) {
            case "enrolled" -> "选课已添加"; case "graded" -> "成绩已保存"; case "dropped" -> "选课已撤销";
            default -> "";
        };
        String url = "<!doctype html><html lang='zh-CN'><head><meta charset='UTF-8'>"
            + "<meta name='viewport' content='width=device-width, initial-scale=1'>"
            + "<title>大学选课管理</title><link rel='stylesheet' href='/assets/app.css'></head><body>";
        try (Connection connection = connect()) {
            var page = new StringBuilder(url);
            page.append("<header><h1>大学选课管理</h1><p>课程数据库实验</p></header><main>");
            if (!flash.isEmpty()) page.append("<p class='flash' role='status'>").append(flash).append("</p>");
            page.append("<section><h2>添加选课</h2><form method='post' action='/enroll' class='enroll'>")
                .append(hidden("token", TOKEN)).append("<label>学生<select name='student' required>")
                .append(options(connection,"SELECT id,name FROM student ORDER BY id"))
                .append("</select></label><label>课程<select name='course' required>")
                .append(options(connection,"SELECT id,title FROM course ORDER BY id"))
                .append("</select></label><button type='submit'>添加选课</button></form></section>");
            page.append("<section><div class='bar'><h2>选课记录</h2><form action='/' method='get'>")
                .append("<label for='q'>搜索</label> <input id='q' name='q' maxlength='80' placeholder='学生或课程' value='")
                .append(html(q)).append("'> <button type='submit'>查找</button></form></div>");
            page.append("<div class='table'><table><thead><tr><th>学生</th><th>课程</th><th>学分</th>")
                .append("<th>成绩</th><th>操作</th></tr></thead><tbody>");
            try (PreparedStatement query = connection.prepareStatement(
                    "SELECT s.id,s.name,c.id,c.title,c.credits,e.grade FROM enrollment e "
                    + "JOIN student s ON e.student_id=s.id JOIN course c ON e.course_id=c.id "
                    + "WHERE lower(s.id||s.name||c.id||c.title) LIKE ? ESCAPE '!' ORDER BY s.id,c.id")) {
                String term = q.toLowerCase(Locale.ROOT).replace("!", "!!").replace("%", "!%").replace("_", "!_");
                query.setString(1, "%" + term + "%");
                try (ResultSet rows = query.executeQuery()) {
                    boolean found = false;
                    while (rows.next()) {
                        found = true;
                        String fields = hidden("token", TOKEN) + hidden("student", rows.getString(1))
                            + hidden("course", rows.getString(3));
                        String grade = Optional.ofNullable(rows.getString(6)).orElse("");
                        page.append("<tr><td>").append(html(rows.getString(2))).append(" <small>")
                            .append(html(rows.getString(1))).append("</small></td><td>")
                            .append(html(rows.getString(4))).append(" <small>").append(html(rows.getString(3)))
                            .append("</small></td><td>").append(rows.getInt(5))
                            .append("</td><td><form action='/grade' method='post'>").append(fields)
                            .append("<input type='number' aria-label='成绩' name='grade' min='0' max='100' required value='")
                            .append(html(grade)).append("'> <button class='light' type='submit'>保存</button></form></td>")
                            .append("<td><form action='/drop' method='post'>").append(fields)
                            .append("<button class='danger' type='submit'>撤销</button></form></td></tr>");
                    }
                    if (!found) page.append("<tr><td colspan='5'>暂无匹配的选课记录</td></tr>");
                }
            }
            return page.append("</tbody></table></div></section></main></body></html>").toString();
        }
    }
}
