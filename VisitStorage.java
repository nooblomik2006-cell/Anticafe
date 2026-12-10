import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Хранит полный снимок антикафе в SQLite; читает прежние архивы статистики. */
public class VisitStorage {
    /** Занятый столик и зафиксированные условия визита. */
    record OccupiedTable(int number, Table.ActiveVisit visit) { }

    /** Неизменяемый снимок всех сохраняемых данных. */
    record State(List<Visit> visits, long retained, List<OccupiedTable> active,
                 List<Reservation> reservations, Tariff tariff, int refundNotice, int lateArrival) {
        State {
            visits = List.copyOf(visits);
            active = List.copyOf(active);
            reservations = List.copyOf(reservations);
        }
    }

    /** Сохраняет статистику с нулевыми удержаниями и настройками по умолчанию.
     * @param visits завершённые визиты
     * @param fileName путь SQLite
     * @throws IOException при ошибке записи
     */
    public void save(List<Visit> visits, String fileName) throws IOException {
        save(visits, 0, fileName);
    }

    /** Сохраняет статистику, пустой зал и настройки по умолчанию.
     * @param visits завершённые визиты
     * @param retainedPrepayments удержания в рублях
     * @param fileName путь SQLite
     * @throws IOException при ошибке записи
     */
    public void save(List<Visit> visits, long retainedPrepayments, String fileName) throws IOException {
        saveState(new State(visits, retainedPrepayments, List.of(), List.of(),
                new Tariff(5, 800, 720), 120, 30), fileName);
    }

    /** Атомарно заменяет полный снимок, откатывая также изменения схемы при ошибке. */
    void saveState(State state, String fileName) throws IOException {
        try (Connection connection = connect(fileName)) {
            connection.setAutoCommit(false);
            try {
                try (Statement sql = connection.createStatement()) {
                    sql.execute("CREATE TABLE IF NOT EXISTS visits (id INTEGER PRIMARY KEY AUTOINCREMENT, "
                            + "table_num INTEGER NOT NULL, minutes INTEGER NOT NULL, rubles INTEGER NOT NULL, guest_name TEXT NOT NULL)");
                    sql.execute("CREATE TABLE IF NOT EXISTS archive_metadata (key TEXT PRIMARY KEY, value INTEGER NOT NULL)");
                    sql.execute("CREATE TABLE IF NOT EXISTS active_visits (table_num INTEGER PRIMARY KEY, guest_name TEXT NOT NULL, "
                            + "start_time TEXT NOT NULL, prepayment INTEGER NOT NULL, rate INTEGER NOT NULL, cap INTEGER NOT NULL, cycle INTEGER NOT NULL)");
                    sql.execute("CREATE TABLE IF NOT EXISTS reservations (id INTEGER PRIMARY KEY, table_num INTEGER NOT NULL, "
                            + "guest_name TEXT NOT NULL, start_time TEXT NOT NULL, prepayment INTEGER NOT NULL, rate INTEGER NOT NULL, "
                            + "cap INTEGER NOT NULL, cycle INTEGER NOT NULL, refund INTEGER NOT NULL, late INTEGER NOT NULL)");
                    sql.execute("CREATE TABLE IF NOT EXISTS settings (id INTEGER PRIMARY KEY CHECK(id = 1), "
                            + "rate INTEGER NOT NULL, cap INTEGER NOT NULL, cycle INTEGER NOT NULL, refund INTEGER NOT NULL, late INTEGER NOT NULL)");
                    for (String table : List.of("visits", "archive_metadata", "active_visits", "reservations", "settings")) {
                        sql.executeUpdate("DELETE FROM " + table);
                    }
                }
                try (PreparedStatement ps = connection.prepareStatement("INSERT INTO visits (table_num, minutes, rubles, guest_name) VALUES (?, ?, ?, ?)")) {
                    for (Visit visit : state.visits()) {
                        ps.setInt(1, visit.tableNumber()); ps.setInt(2, visit.durationMinutes());
                        ps.setLong(3, visit.totalRubles()); ps.setString(4, visit.guestName()); ps.executeUpdate();
                    }
                }
                try (PreparedStatement ps = connection.prepareStatement("INSERT INTO archive_metadata VALUES (?, ?)")) {
                    ps.setString(1, "retained"); ps.setLong(2, state.retained()); ps.executeUpdate();
                    ps.setString(1, "state_version"); ps.setLong(2, 1); ps.executeUpdate();
                }
                try (PreparedStatement ps = connection.prepareStatement("INSERT INTO active_visits VALUES (?, ?, ?, ?, ?, ?, ?)")) {
                    for (OccupiedTable occupied : state.active()) {
                        Table.ActiveVisit visit = occupied.visit();
                        bindVisit(ps, occupied.number(), visit.guestName(), visit.startTime(), visit.prepayment(), visit.tariff());
                        ps.executeUpdate();
                    }
                }
                try (PreparedStatement ps = connection.prepareStatement("INSERT INTO reservations (table_num, guest_name, start_time, prepayment, rate, cap, cycle, refund, late) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)")) {
                    for (Reservation reservation : state.reservations()) {
                        bindVisit(ps, reservation.tableNumber(), reservation.guestName(), reservation.startTime(), reservation.prepayment(), reservation.tariff());
                        ps.setInt(8, reservation.refundNoticeMinutes()); ps.setInt(9, reservation.lateArrivalMinutes()); ps.executeUpdate();
                    }
                }
                try (PreparedStatement ps = connection.prepareStatement("INSERT INTO settings VALUES (1, ?, ?, ?, ?, ?)")) {
                    ps.setInt(1, state.tariff().pricePerMinute()); ps.setInt(2, state.tariff().cyclePriceCap());
                    ps.setInt(3, state.tariff().cycleMinutes()); ps.setInt(4, state.refundNotice());
                    ps.setInt(5, state.lateArrival()); ps.executeUpdate();
                }
                connection.commit();
            } catch (SQLException | RuntimeException failure) {
                try { connection.rollback(); } catch (SQLException rollback) { failure.addSuppressed(rollback); }
                throw failure;
            }
        } catch (SQLException | RuntimeException e) {
            throw new IOException("Не удалось сохранить архив", e);
        }
    }

    /** Заполняет общие поля активного визита и брони. */
    private void bindVisit(PreparedStatement ps, int number, String name, Instant start, int prepayment, Tariff tariff) throws SQLException {
        ps.setInt(1, number); ps.setString(2, name); ps.setString(3, start.toString()); ps.setInt(4, prepayment);
        ps.setInt(5, tariff.pricePerMinute()); ps.setInt(6, tariff.cyclePriceCap()); ps.setInt(7, tariff.cycleMinutes());
    }

    /** Загружает завершённые визиты.
     * @param fileName путь SQLite
     * @return неизменяемый список визитов
     * @throws IOException при ошибке чтения или неверных данных
     */
    public List<Visit> load(String fileName) throws IOException {
        return loadState(fileName).visits();
    }

    /** Загружает удержания; в старом архиве без метаданных возвращает ноль.
     * @param fileName путь SQLite
     * @return удержания в рублях
     * @throws IOException при ошибке чтения или неверных данных
     */
    public long loadRetainedPrepayments(String fileName) throws IOException {
        return loadState(fileName).retained();
    }

    /** Читает и проверяет снимок в одной транзакции без изменения исходного файла. */
    State loadState(String fileName) throws IOException {
        try {
            if (fileName == null || !Files.isRegularFile(Path.of(fileName))) {
                throw new IOException("Файл архива не найден");
            }
            try (Connection connection = connect(fileName)) {
                try (Statement sql = connection.createStatement()) { sql.execute("PRAGMA query_only = ON"); }
                connection.setAutoCommit(false);
                List<Visit> visits = new ArrayList<>();
                try (Statement sql = connection.createStatement(); ResultSet rs = sql.executeQuery("SELECT * FROM visits ORDER BY id")) {
                    while (rs.next()) {
                        int number = integer(rs, "table_num");
                        checkTable(number); checkName(rs.getString("guest_name"));
                        int minutes = integer(rs, "minutes"); long rubles = rs.getLong("rubles");
                        require(!rs.wasNull(), "Отсутствует стоимость визита");
                        require(minutes >= 0 && rubles >= 0, "Неверный завершённый визит");
                        visits.add(new Visit(number, minutes, rubles, rs.getString("guest_name")));
                    }
                }
                long retained = 0;
                Long version = null;
                if (exists(connection, "archive_metadata")) {
                    try (Statement sql = connection.createStatement(); ResultSet rs = sql.executeQuery("SELECT key, value FROM archive_metadata")) {
                        while (rs.next()) {
                            long value = rs.getLong(2);
                            require(!rs.wasNull(), "Отсутствует значение метаданных");
                            if ("retained".equals(rs.getString(1))) retained = value;
                            if ("state_version".equals(rs.getString(1))) version = value;
                        }
                    }
                }
                require(retained >= 0, "Отрицательные удержания");
                if (version == null) {
                    require(!exists(connection, "settings") && !exists(connection, "active_visits") && !exists(connection, "reservations"), "Неполный снимок состояния");
                    return new State(visits, retained, List.of(), List.of(), new Tariff(5, 800, 720), 120, 30);
                }
                require(version == 1, "Неподдерживаемая версия архива");
                Tariff tariff;
                int refund, late;
                try (Statement sql = connection.createStatement(); ResultSet rs = sql.executeQuery("SELECT * FROM settings")) {
                    require(rs.next(), "Отсутствуют настройки");
                    require(integer(rs, "id") == 1, "Неверные настройки");
                    tariff = tariff(rs); refund = integer(rs, "refund"); late = integer(rs, "late");
                    require(refund >= 0 && late >= 0 && (long) tariff.pricePerMinute() * late * 2 <= Integer.MAX_VALUE, "Неверные настройки");
                    require(!rs.next(), "Повторные настройки");
                }
                List<OccupiedTable> active = new ArrayList<>();
                Set<Integer> occupied = new HashSet<>();
                try (Statement sql = connection.createStatement(); ResultSet rs = sql.executeQuery("SELECT * FROM active_visits ORDER BY table_num")) {
                    while (rs.next()) {
                        int number = integer(rs, "table_num"); checkTable(number);
                        require(occupied.add(number), "Повторный активный визит");
                        String name = rs.getString("guest_name"); checkName(name);
                        int prepayment = integer(rs, "prepayment"); require(prepayment >= 0, "Неверная предоплата");
                        active.add(new OccupiedTable(number, new Table.ActiveVisit(name, Instant.parse(rs.getString("start_time")), tariff(rs), prepayment)));
                    }
                }
                List<Reservation> reservations = new ArrayList<>();
                try (Statement sql = connection.createStatement(); ResultSet rs = sql.executeQuery("SELECT * FROM reservations ORDER BY id")) {
                    while (rs.next()) {
                        int number = integer(rs, "table_num"); checkTable(number);
                        String name = rs.getString("guest_name"); checkName(name);
                        int prepayment = integer(rs, "prepayment"), notice = integer(rs, "refund"), grace = integer(rs, "late");
                        require(prepayment >= 0 && notice >= 0 && grace >= 0, "Неверные условия брони");
                        Reservation reservation = new Reservation(number, name, Instant.parse(rs.getString("start_time")), prepayment, tariff(rs), notice, grace);
                        reservation.refundDeadline(); reservation.arrivalDeadline();
                        for (Reservation previous : reservations) {
                            require(previous.tableNumber() != number || reservation.startTime().isAfter(previous.arrivalDeadline())
                                    || reservation.arrivalDeadline().isBefore(previous.startTime()), "Пересечение броней");
                        }
                        reservations.add(reservation);
                    }
                }
                return new State(visits, retained, active, reservations, tariff, refund, late);
            }
        } catch (SQLException | RuntimeException e) {
            throw new IOException("Не удалось загрузить архив", e);
        }
    }

    /** Читает целое без молчаливого переполнения или замены NULL нулём. */
    private int integer(ResultSet rs, String column) throws SQLException {
        long value = rs.getLong(column);
        require(!rs.wasNull() && value >= Integer.MIN_VALUE && value <= Integer.MAX_VALUE, "Неверное целое: " + column);
        return (int) value;
    }

    /** Читает зафиксированный тариф. */
    private Tariff tariff(ResultSet rs) throws SQLException {
        return new Tariff(integer(rs, "rate"), integer(rs, "cap"), integer(rs, "cycle"));
    }

    /** Проверяет наличие таблицы без изменения схемы. */
    private boolean exists(Connection connection, String table) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement("SELECT 1 FROM sqlite_master WHERE type = 'table' AND name = ?")) {
            ps.setString(1, table);
            try (ResultSet rs = ps.executeQuery()) { return rs.next(); }
        }
    }

    /** Проверяет диапазон столика. */
    private void checkTable(int number) { require(number >= 1 && number <= Anticafe.TABLE_COUNT, "Неверный столик"); }

    /** Проверяет сохранённое имя. */
    private void checkName(String name) { require(name != null && !name.trim().isEmpty(), "Не задан гость"); }

    /** Отклоняет повреждённый снимок до изменения модели. */
    private void require(boolean condition, String message) {
        if (!condition) throw new IllegalArgumentException(message);
    }

    /** Открывает SQLite по непустому пути. */
    private Connection connect(String fileName) throws SQLException {
        if (fileName == null || fileName.trim().isEmpty()) throw new SQLException("Не задан файл архива");
        return DriverManager.getConnection("jdbc:sqlite:" + fileName);
    }
}
