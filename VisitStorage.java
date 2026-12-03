import java.io.IOException;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

/** Хранит архив завершённых визитов и удержанных предоплат в SQLite. */
public class VisitStorage {

    /** Сохраняет архив без удержанных предоплат.
     * @throws IOException при ошибке записи SQLite
     * @param visits завершённые визиты
     * @param fileName путь к файлу SQLite
     */
    public void save(List<Visit> visits, String fileName) throws IOException {
        save(visits, 0, fileName);
    }

    /** Атомарно заменяет визиты и удержанные предоплаты в одной транзакции.
     * @throws IOException при ошибке записи SQLite
     * @param visits завершённые визиты
     * @param retainedPrepayments сумма удержанных предоплат в рублях
     * @param fileName путь к файлу SQLite
     */
    public void save(List<Visit> visits, long retainedPrepayments, String fileName) throws IOException {
        try (Connection connection = connect(fileName)) {
            connection.setAutoCommit(false);
            createTable(connection);
            try (Statement statement = connection.createStatement()) {
                statement.execute("DELETE FROM visits");
            }
            String sql = "INSERT INTO visits (table_num, minutes, rubles, guest_name) "
                    + "VALUES (?, ?, ?, ?)";
            try (PreparedStatement ps = connection.prepareStatement(sql)) {
                for (Visit visit : visits) {
                    ps.setInt(1, visit.tableNumber());
                    ps.setInt(2, visit.durationMinutes());
                    ps.setLong(3, visit.totalRubles());
                    ps.setString(4, visit.guestName());
                    ps.executeUpdate();
                }
            }
            try (PreparedStatement ps = connection.prepareStatement(
                    "INSERT OR REPLACE INTO archive_metadata (key, value) VALUES ('retained', ?)")) {
                ps.setLong(1, retainedPrepayments);
                ps.executeUpdate();
            }
            connection.commit();
        } catch (SQLException e) {
            throw new IOException("Не удалось сохранить архив", e);
        }
    }

    /** Загружает визиты в порядке записи; поддерживает архивы прежней схемы.
     * @throws IOException при ошибке чтения SQLite
     * @param fileName путь к файлу SQLite
     * @return неизменяемый список визитов
     */
    public List<Visit> load(String fileName) throws IOException {
        List<Visit> visits = new ArrayList<>();
        try (Connection connection = connect(fileName)) {
            createTable(connection);
            String sql = "SELECT table_num, minutes, rubles, guest_name "
                    + "FROM visits ORDER BY id";
            try (Statement statement = connection.createStatement();
                 ResultSet rs = statement.executeQuery(sql)) {
                while (rs.next()) {
                    visits.add(new Visit(
                            rs.getInt("table_num"),
                            rs.getInt("minutes"),
                            rs.getLong("rubles"),
                            rs.getString("guest_name")));
                }
            }
        } catch (SQLException e) {
            throw new IOException("Не удалось загрузить архив", e);
        }
        return List.copyOf(visits);
    }

    /** Открывает соединение с указанным файлом SQLite.
     * @throws SQLException при пустом имени или ошибке соединения
     */
    private Connection connect(String fileName) throws SQLException {
        if (fileName == null || fileName.trim().isEmpty()) {
            throw new SQLException("Не задан файл архива");
        }
        return DriverManager.getConnection("jdbc:sqlite:" + fileName);
    }

    /** Читает удержанные предоплаты; для старого архива возвращает ноль.
     * @throws IOException при ошибке чтения SQLite
     * @param fileName путь к файлу SQLite
     * @return сумма удержаний в рублях
     */
    public long loadRetainedPrepayments(String fileName) throws IOException {
        try (Connection connection = connect(fileName)) {
            createTable(connection);
            try (Statement statement = connection.createStatement();
                 ResultSet rs = statement.executeQuery(
                         "SELECT value FROM archive_metadata WHERE key = 'retained'")) {
                return rs.next() ? rs.getLong(1) : 0;
            }
        } catch (SQLException e) {
            throw new IOException("Не удалось загрузить удержанные предоплаты", e);
        }
    }

    /** Создаёт недостающие таблицы архива, сохраняя существующие записи.
     * @throws SQLException при ошибке изменения схемы
     */
    private void createTable(Connection connection) throws SQLException {
        String sql = "CREATE TABLE IF NOT EXISTS visits ("
                + "id INTEGER PRIMARY KEY AUTOINCREMENT, "
                + "table_num INTEGER NOT NULL, "
                + "minutes INTEGER NOT NULL, "
                + "rubles INTEGER NOT NULL, "
                + "guest_name TEXT NOT NULL)";
        try (Statement statement = connection.createStatement()) {
            statement.execute(sql);
            statement.execute("CREATE TABLE IF NOT EXISTS archive_metadata ("
                    + "key TEXT PRIMARY KEY, value INTEGER NOT NULL)");
        }
    }

}
