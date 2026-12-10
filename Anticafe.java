import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.OptionalLong;
import java.util.stream.IntStream;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/** Управляет залом, тарифом и архивом визитов антикафе. */
public class Anticafe {
    private static final Logger LOGGER = LogManager.getLogger(Anticafe.class);
    /** Количество столиков в зале. */
    public static final int TABLE_COUNT = 10;

    private Tariff tariff = new Tariff(5, 800, 12 * 60);
    private int refundNoticeMinutes = 120;
    private int lateArrivalMinutes = 30;
    private final Table[] tables = new Table[TABLE_COUNT];
    private final List<Visit> visits = new ArrayList<>();
    private final ReservationBook reservationBook = new ReservationBook();

    /** Инициализирует зал с десятью свободными столиками. */
    public Anticafe() {
        for (int i = 0; i < tables.length; i++) {
            tables[i] = new Table(i + 1);
        }
    }

    /** Возвращает тариф для новых визитов и броней.
     * @return текущий тариф
     */
    public Tariff getTariff() {
        return tariff;
    }

    /** Возвращает срок бесплатной отмены для новых броней в минутах.
     * @return срок бесплатной отмены в минутах
     */
    public int getRefundNoticeMinutes() {
        return refundNoticeMinutes;
    }

    /** Возвращает допустимое опоздание для новых броней в минутах.
     * @return разрешённое опоздание в минутах
     */
    public int getLateArrivalMinutes() {
        return lateArrivalMinutes;
    }

    /** Рассчитывает предоплату за удвоенное время ожидания гостя.
     * @return предоплата в рублях
     */
    public int getReservationPrepayment() {
        return Math.toIntExact((long) tariff.pricePerMinute() * lateArrivalMinutes * 2);
    }

    /** Возвращает столик по номеру, либо пустой результат вне диапазона. */
    private Optional<Table> findTable(int tableNumber) {
        if (tableNumber < 1 || tableNumber > tables.length) {
            return Optional.empty();
        }
        return Optional.of(tables[tableNumber - 1]);
    }

    /** Начинает визит с текущим тарифом; возвращает false при неверных данных или занятом столике.
     * @param tableNumber номер столика от 1 до 10
     * @param startTime момент начала визита или брони
     * @param guestName имя гостя
     * @return удалась ли посадка
     */
    public boolean seatGuest(int tableNumber, Instant startTime, String guestName) {
        boolean seated = findTable(tableNumber)
                .map(table -> table.occupy(guestName, startTime, tariff, 0))
                .orElse(false);
        if (seated) {
            LOGGER.info("Guest seated at table {}", tableNumber);
        }
        return seated;
    }

    /** Архивирует визит и освобождает столик; при отсутствии визита или неверном времени ничего не меняет.
     * @param tableNumber номер столика от 1 до 10
     * @param endTime момент завершения визита
     * @return запись визита либо пустой результат
     */
    public Optional<Visit> finishVisit(int tableNumber, Instant endTime) {
        Optional<Visit> completed = findTable(tableNumber).flatMap(table -> table.finishVisit(endTime));
        completed.ifPresent(visit -> {
            visits.add(visit);
            LOGGER.info("Visit finished: table {}, minutes {}, total {}",
                    tableNumber, visit.durationMinutes(), visit.totalRubles());
        });
        return completed;
    }

    /** Возвращает количество завершённых визитов.
     * @return число завершённых визитов
     */
    public int getVisitCount() {
        return visits.size();
    }

    /** Складывает полные цены завершённых визитов и удержанные предоплаты по несостоявшимся броням.
     * @return суммарная выручка в рублях
     * @throws ArithmeticException если выручка превышает диапазон long
     */
    public long getTotalRevenue() {
        long total = visits.stream()
                .mapToLong(Visit::totalRubles)
                .reduce(0L, Math::addExact);
        return Math.addExact(total, reservationBook.retainedPrepayments());
    }

    /** Возвращает среднюю длительность завершённых визитов или ноль при пустом архиве.
     * @return средняя длительность в минутах или ноль
     */
    public double getAverageVisitMinutes() {
        return visits.stream()
                .mapToInt(Visit::durationMinutes)
                .average()
                .orElse(0.0);
    }

    /** Возвращает число визитов столика или пустой результат при неверном номере.
     * @param tableNumber номер столика от 1 до 10
     * @return число визитов либо пустой результат
     */
    public OptionalInt getTableVisitCount(int tableNumber) {
        return findTable(tableNumber).isPresent() ? OptionalInt.of(countVisits(tableNumber)) : OptionalInt.empty();
    }

    /** Подсчитывает завершённые визиты столика. */
    private int countVisits(int tableNumber) {
        long count = visits.stream()
                .filter(visit -> visit.tableNumber() == tableNumber)
                .count();
        return Math.toIntExact(count);
    }

    /** Возвращает выручку столика без отменённых броней или пустой результат при неверном номере.
     * @param tableNumber номер столика от 1 до 10
     * @return выручка столика в рублях либо пустой результат
     * @throws ArithmeticException если выручка превышает диапазон long
     */
    public OptionalLong getTableRevenue(int tableNumber) {
        return findTable(tableNumber).isPresent() ? OptionalLong.of(sumRevenue(tableNumber))
                : OptionalLong.empty();
    }

    /** Складывает цены завершённых визитов столика. */
    private long sumRevenue(int tableNumber) {
        return visits.stream()
                .filter(visit -> visit.tableNumber() == tableNumber)
                .mapToLong(Visit::totalRubles)
                .reduce(0L, Math::addExact);
    }

    /** Возвращает все столики с наибольшим числом визитов или пустой список при пустом архиве.
     * @return номера лидеров по числу визитов
     */
    public List<Integer> getMostPopularTables() {
        return findLeadingTables(IntStream.rangeClosed(1, tables.length).mapToLong(this::countVisits).toArray());
    }

    /** Возвращает все столики с наибольшей выручкой от визитов или пустой список при пустом архиве.
     * @return номера лидеров по выручке
     * @throws ArithmeticException если выручка столика превышает диапазон long
     */
    public List<Integer> getMostProfitableTables() {
        return findLeadingTables(IntStream.rangeClosed(1, tables.length).mapToLong(this::sumRevenue).toArray());
    }

    /** Возвращает номера столиков с одинаковым максимальным показателем. */
    private List<Integer> findLeadingTables(long[] values) {
        if (visits.isEmpty()) {
            return List.of();
        }
        long maximum = Arrays.stream(values).max().orElseThrow();
        return IntStream.rangeClosed(1, values.length)
                .filter(tableNumber -> values[tableNumber - 1] == maximum)
                .boxed()
                .toList();
    }

    /** Возвращает полные минуты визита или пустой результат, если время не задано, предшествует посадке либо визита нет.
     * @param tableNumber номер столика от 1 до 10
     * @param currentTime момент выполнения операции
     * @return полные минуты либо пустой результат, в том числе при выходе за диапазон int
     */
    public OptionalInt getCurrentMinutes(int tableNumber, Instant currentTime) {
        return findTable(tableNumber).map(table -> table.currentMinutes(currentTime)).orElseGet(OptionalInt::empty);
    }

    /** Возвращает стоимость активного визита с учётом предоплаты или пустой результат, если расчёт невозможен.
     * @param tableNumber номер столика от 1 до 10
     * @param currentTime момент выполнения операции
     * @return стоимость в рублях либо пустой результат
     */
    public OptionalLong getCurrentPrice(int tableNumber, Instant currentTime) {
        return findTable(tableNumber).map(table -> table.currentPrice(currentTime)).orElseGet(OptionalLong::empty);
    }

    /** Складывает цены активных визитов на заданный момент; null не является моментом расчёта.
     * @param currentTime момент выполнения операции
     * @return сумма в рублях
     * @throws IllegalArgumentException если не задан момент расчёта
     * @throws ArithmeticException если сумма превышает диапазон long
     */
    public long getTotalCurrentPrice(Instant currentTime) {
        if (currentTime == null) {
            throw new IllegalArgumentException("Не задано время расчёта");
        }
        return Arrays.stream(tables)
                .mapToLong(table -> table.currentPrice(currentTime).orElse(0))
                .reduce(0L, Math::addExact);
    }

    /** Проверяет, существует ли столик и свободен ли он.
     * @param tableNumber номер столика от 1 до 10
     * @return существует ли столик и свободен ли он
     */
    public boolean isTableFree(int tableNumber) {
        return findTable(tableNumber).map(Table::isFree).orElse(false);
    }

    /** Возвращает имя текущего гостя или пустой результат.
     * @param tableNumber номер столика от 1 до 10
     * @return имя гостя либо пустой результат
     */
    public Optional<String> getGuestName(int tableNumber) {
        return findTable(tableNumber).flatMap(Table::guestName);
    }

    /** Записывает полное состояние зала, броней, настроек и статистики в SQLite.
     * @param fileName путь к файлу SQLite
     * @throws IOException при ошибке записи SQLite
     */
    public void saveArchive(String fileName) throws IOException {
        VisitStorage storage = new VisitStorage();
        List<VisitStorage.OccupiedTable> active = new ArrayList<>();
        for (int i = 0; i < tables.length; i++) {
            int number = i + 1;
            tables[i].snapshot().ifPresent(visit -> active.add(new VisitStorage.OccupiedTable(number, visit)));
        }
        storage.saveState(new VisitStorage.State(visits, reservationBook.retainedPrepayments(),
                active, reservationBook.snapshot(), tariff, refundNoticeMinutes, lateArrivalMinutes), fileName);
        LOGGER.info("Archive saved to {}", fileName);
    }

    /** Заменяет всё состояние только после успешного чтения и проверки полного снимка.
     * @param fileName путь к файлу SQLite
     * @throws IOException при ошибке чтения SQLite
     */
    public void loadArchive(String fileName) throws IOException {
        VisitStorage storage = new VisitStorage();
        VisitStorage.State state = storage.loadState(fileName);
        Table[] loadedTables = new Table[TABLE_COUNT];
        for (int i = 0; i < loadedTables.length; i++) loadedTables[i] = new Table(i + 1);
        for (VisitStorage.OccupiedTable occupied : state.active()) {
            Table.ActiveVisit visit = occupied.visit();
            loadedTables[occupied.number() - 1].occupy(visit.guestName(), visit.startTime(),
                    visit.tariff(), visit.prepayment());
        }
        visits.clear();
        visits.addAll(state.visits());
        System.arraycopy(loadedTables, 0, tables, 0, TABLE_COUNT);
        reservationBook.restore(state.reservations(), state.retained());
        tariff = state.tariff();
        refundNoticeMinutes = state.refundNotice();
        lateArrivalMinutes = state.lateArrival();
        LOGGER.info("Archive loaded: {} visits", visits.size());
    }

    /** Ищет бронь по номеру, имени без краевых пробелов и точному времени начала.
     * @param tableNumber номер столика от 1 до 10
     * @param guestName имя гостя
     * @param startTime момент начала визита или брони
     * @return найденная бронь либо пустой результат
     */
    public Optional<Reservation> findReservation(int tableNumber, String guestName, Instant startTime) {
        return reservationBook.findReservation(tableNumber, guestName, startTime);
    }

    /** Фиксирует текущие условия для будущей брони; при неверных данных или пересечении возвращает пустой результат.
     * @param tableNumber номер столика от 1 до 10
     * @param guestName имя гостя
     * @param startTime момент начала визита или брони
     * @param currentTime момент выполнения операции
     * @return созданная бронь либо пустой результат
     */
    public Optional<Reservation> createReservation(int tableNumber, String guestName,
                                                   Instant startTime, Instant currentTime) {
        if (findTable(tableNumber).isEmpty()) {
            return Optional.empty();
        }
        return reservationBook.createReservation(tableNumber, guestName, startTime, currentTime,
                tariff, refundNoticeMinutes, lateArrivalMinutes, getReservationPrepayment());
    }

    /** Отменяет бронь и сообщает, возвращена ли предоплата или почему отмена не состоялась.
     * @param tableNumber номер столика от 1 до 10
     * @param guestName имя гостя
     * @param startTime момент начала визита или брони
     * @param currentTime момент выполнения операции
     * @return результат отмены
     */
    public CancellationResult cancelReservation(int tableNumber, String guestName,
                                                Instant startTime, Instant currentTime) {
        return reservationBook.cancelReservation(tableNumber, guestName, startTime, currentTime);
    }

    /** Начинает визит по сохранённому тарифу; при опоздании снимает бронь и удерживает предоплату.
     * @param tableNumber номер столика от 1 до 10
     * @param guestName имя гостя
     * @param startTime момент начала визита или брони
     * @param currentTime момент выполнения операции
     * @return удалась ли посадка
     */
    public boolean seatByReservation(int tableNumber, String guestName, Instant startTime, Instant currentTime) {
        return findTable(tableNumber)
                .map(table -> reservationBook.seatByReservation(table, tableNumber, guestName, startTime, currentTime))
                .orElse(false);
    }

    /** Снимает просроченные брони и однократно учитывает удержанную предоплату.
     * @param currentTime момент выполнения операции
     * @return число снятых броней
     */
    public int cleanupExpiredReservations(Instant currentTime) {
        return reservationBook.cleanupExpiredReservations(currentTime);
    }

    /** Возвращает неизменяемый список по времени начала; для неверного номера и при отсутствии броней список пуст.
     * @param tableNumber номер столика от 1 до 10
     * @return неизменяемый снимок броней столика
     */
    public List<Reservation> getTableReservations(int tableNumber) {
        return reservationBook.getTableReservations(tableNumber);
    }

    /** Заменяет тариф и условия новых броней только если все настройки допустимы.
     * @param pricePerMinute цена минуты в рублях
     * @param cyclePriceCap верхний предел стоимости цикла в рублях
     * @param cycleMinutes длительность цикла в минутах
     * @param refundNoticeMinutes срок для возврата предоплаты в минутах
     * @param lateArrivalMinutes допустимое опоздание в минутах
     * @return применены ли новые настройки
     */
    public boolean configure(int pricePerMinute, int cyclePriceCap, int cycleMinutes,
                             int refundNoticeMinutes, int lateArrivalMinutes) {
        if (pricePerMinute <= 0 || cyclePriceCap <= 0 || cycleMinutes <= 0
                || refundNoticeMinutes < 0 || lateArrivalMinutes < 0
                || (long) pricePerMinute * lateArrivalMinutes * 2 > Integer.MAX_VALUE) {
            return false;
        }
        tariff = new Tariff(pricePerMinute, cyclePriceCap, cycleMinutes);
        this.refundNoticeMinutes = refundNoticeMinutes;
        this.lateArrivalMinutes = lateArrivalMinutes;
        LOGGER.info("Settings updated: {} rub/min, cycle {} min, cap {} rub",
                pricePerMinute, cycleMinutes, cyclePriceCap);
        return true;
    }
}
