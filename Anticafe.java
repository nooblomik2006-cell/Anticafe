import java.time.Instant;
import java.util.ArrayList;
import java.io.IOException;
import java.util.stream.Collectors;
import java.util.Arrays;
import java.util.Comparator;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/** Управляет десятью столиками, тарифами, бронями и архивной статистикой. */
public class Anticafe {
    private static final Logger LOGGER = LogManager.getLogger(Anticafe.class);
    private int PPM = 5;
    private int fallCost = 800;
    private int minFallTime = 12 * 60;
    private int minFreeBack = 120;
    private int rezervFallMin = 30;
    private long retainedPrepayments = 0;
    private final Table[] tables = new Table[10];
    private final ArrayList<Visit> visits = new ArrayList<>();
    private final ArrayList<Reservation> reservations = new ArrayList<>();

    /** Создаёт антикафе с десятью свободными столиками. */
    public Anticafe(){
        for (int i = 0; i < tables.length;i++){
            tables[i] = new Table(i+1);
        }
    }

    /** Возвращает стоимость минуты в рублях. */
    public int getPPM() {
        return PPM;
    }

    /** Возвращает максимальную стоимость одного расчётного цикла. */
    public int getFallCost() {
        return fallCost;
    }

    /** Возвращает длительность расчётного цикла в минутах. */
    public int getMinFallTime() {
        return minFallTime;
    }

    /** Возвращает границу возврата предоплаты до начала брони в минутах. */
    public int getMinFreeBack() {
        return minFreeBack;
    }

    /** Возвращает допустимое опоздание по брони в минутах. */
    public int getRezervFallMin() {
        return rezervFallMin;
    }

    /** Ищет столик по номеру от 1 до 10; возвращает null при неверном номере. */
    private Table findTable(int number){
        if (number < 1 || number > tables.length){
            return null;
        }else{
            return tables[number - 1];
        }
    }

    /** Рассчитывает предоплату по текущим правилам бронирования. */
    public int getRezervCost(){
        return Math.toIntExact((long) PPM * rezervFallMin * 2);
    }

    /** Ограничивает поминутную стоимость максимальной ценой цикла. */
    private int calculateCyclePrice(int minutes, int PPM, int fallCost) {
        long price = (long) minutes * PPM;

        if (price > fallCost) {
            return fallCost;
        }

        return (int) price;
    }

    /** Складывает стоимость полных циклов и оставшихся полных минут. */
    private int calculateVisitPrice(int durationMinutes, int PPM, int fallCost, int minFallTime){
        int cycles = durationMinutes / minFallTime;
        int leftMin = durationMinutes % minFallTime;

        return Math.toIntExact((long) cycles * fallCost + calculateCyclePrice(leftMin, PPM, fallCost));
    }

    /** Начинает визит на свободном столике; неверные данные возвращают false. */
    public boolean seatGuest(int num, Instant startTime, String guestName){
        Table table = findTable(num);
        if (table == null){
            return false;
        } else {
            boolean seated = table.occupy(guestName, startTime, PPM, fallCost, minFallTime, 0);
            if (seated) {
                LOGGER.info("Guest seated at table {}", num);
            }
            return seated;
        }
    }

    /** Завершает визит и архивирует оплату; возвращает null для неверного времени или столика. */
    public Visit finishVisit(int num, Instant endTime) {
        Table table = findTable(num);


        if (table == null) {
            return null;
        }
        String name = table.getGuestName();
        int prepayment = table.getPrepayment();
        int visitPPM = table.getPPM();
        int visitFallCost = table.getFallCost();
        int visitMinFallTime = table.getMinFallTime();
        int minutes = table.timeCount(endTime);

        if (minutes == -1) {
            return null;
        }

        int price = calculateVisitPrice(minutes, visitPPM, visitFallCost, visitMinFallTime);
        if (prepayment > price){
            price = prepayment;
        }
        table.setTableFree(endTime);
        Visit visit = new Visit(num, minutes, price, name);
        visits.add(visit);
        LOGGER.info("Visit finished: table {}, minutes {}, total {}", num, minutes, price);
        return visit;
    }
    /** Возвращает число завершённых визитов. */
    public int getVisitCount(){
        return visits.size();
    }

    /** Возвращает выручку завершённых визитов и удержанные предоплаты без двойного учёта. */
    public long getTotalRevenue(){
        long total = visits.stream()
                .mapToLong(visit -> visit.getTotalRubles())
                .sum();
        return total + retainedPrepayments;
    }
    /** Возвращает среднюю длительность завершённых визитов; для пустого архива — ноль. */
    public double getAverageVisitMinutes() {
        return visits.stream()
                .mapToInt(visit -> visit.getDurationMinutes())
                .average()
                .orElse(0.0);
    }

    /** Возвращает число визитов столика или -1 при неверном номере. */
    public int getTableVisitCount(int num){
        if (findTable(num) == null) {
            return -1;
        }
        long count = visits.stream()
                .filter(visit -> visit.getTableNum() == num)
                .count();
        return Math.toIntExact(count);
    }

    /** Возвращает выручку визитов столика или -1 при неверном номере. */
    public long getTableRevenue(int num){

        if (findTable(num) == null) {
            return -1;
        }
        return visits.stream()
                .filter(visit -> visit.getTableNum() == num)
                .mapToLong(visit -> visit.getTotalRubles())
                .sum();
    }
    /** Возвращает все столики с максимальным числом завершённых визитов. */
    public ArrayList<Integer> getMostPopularTables(){
        long[] counts = new long[tables.length];
        for (int i = 0; i < tables.length; i++) {
            counts[i] = getTableVisitCount(i + 1);
        }
        return findLeadingTables(counts);
    }

    /** Возвращает все столики с максимальной выручкой завершённых визитов. */
    public ArrayList<Integer> getMostProfitableTables(){
        long[] revenues = new long[tables.length];
        for (int i = 0; i < tables.length; i++) {
            revenues[i] = getTableRevenue(i + 1);
        }
        return findLeadingTables(revenues);
    }

    /** Возвращает номера столиков с максимальным значением в массиве статистики. */
    private ArrayList<Integer> findLeadingTables(long[] values) {
        ArrayList<Integer> result = new ArrayList<>();
        if (visits.isEmpty()) {
            return result;
        }
        long maximum = Arrays.stream(values).max().orElse(0);
        for (int i = 0; i < values.length; i++) {
            if (values[i] == maximum) {
                result.add(i + 1);
            }
        }
        return result;
    }
    /** Возвращает полные минуты текущего визита или -1, если визита нет. */
    public int getCurrentMinutes(int num, Instant currentTime){
        Table currentTable = findTable(num);
        if (currentTime != null && currentTable != null){
            return currentTable.timeCount(currentTime);
        } else {
            return -1;
        }
    }

    /** Возвращает стоимость текущего визита с предоплатой или -1, если визита нет. */
    public int getCurrentPrice(int num, Instant currentTime) {
        int minutes = getCurrentMinutes(num, currentTime);

        if (minutes == -1) {
            return -1;
        }
        Table table = findTable(num);

        int price = calculateVisitPrice(minutes, table.getPPM(), table.getFallCost(), table.getMinFallTime());
        if (table.getPrepayment() > price) {
            price = table.getPrepayment();
        }
        return price;
    }

    /** Складывает стоимость всех текущих визитов на один момент времени. */
    public long getTotalCurrentPrice(Instant currentTime){
        if (currentTime == null){
            return -1;
        }
        return Arrays.stream(tables)
                .mapToLong(table -> getCurrentPrice(table.getNumber(), currentTime))
                .filter(price -> price > 0)
                .sum();
    }
    /** Проверяет, существует ли столик и свободен ли он. */
    public boolean isTableFree(int num){
        Table currentTable = findTable(num);
        if(currentTable == null){
            return false;
        }
        return currentTable.isFree();
    }

    /** Возвращает имя текущего гостя или null. */
    public String getGuestName(int num){
        Table currentTable = findTable(num);
        if (currentTable == null){
            return null;
        }
        return currentTable.getGuestName();
    }

    /** Сохраняет завершённые визиты и удержанные предоплаты в SQLite.
     * @throws IOException если архив не удалось записать
     */
    public void saveArchive(String fileName) throws IOException {
        VisitStorage storage = new VisitStorage();
        storage.save(visits, retainedPrepayments, fileName);
        LOGGER.info("Archive saved to {}", fileName);
    }

    /** Заменяет архивную статистику данными SQLite после успешного чтения.
     * @throws IOException если архив не удалось прочитать
     */
    public void loadArchive(String fileName) throws IOException {
        VisitStorage storage = new VisitStorage();
        ArrayList<Visit> loadedVisits = storage.load(fileName);
        long loadedRetained = storage.loadRetainedPrepayments(fileName);

        visits.clear();
        visits.addAll(loadedVisits);
        retainedPrepayments = loadedRetained;
        LOGGER.info("Archive loaded: {} visits", visits.size());
    }

    /** Ищет бронь по столику, имени и точному времени начала. */
    private Reservation findReservation(int num, String guestName, Instant startTime){
        if (guestName == null || startTime == null) {
            return null;
        }
        String cleanName = guestName.trim();
        return reservations.stream()
                .filter(reservation -> reservation.getTableNum() == num)
                .filter(reservation -> reservation.getGuestName().equals(cleanName))
                .filter(reservation -> reservation.getStartTime().equals(startTime))
                .findFirst()
                .orElse(null);
    }

    /** Создаёт будущую бронь без пересечения периодов ожидания на одном столике. */
    public Reservation createReservation(int num, String guestName,
                                         Instant startTime, Instant currentTime) {
        Table currentTable = findTable(num);

        if (currentTable == null) {
            return null;
        }

        if (guestName == null || guestName.trim().isEmpty()) {
            return null;
        }

        if (startTime == null || currentTime == null) {
            return null;
        }

        if (!startTime.isAfter(currentTime)) {
            return null;
        }

        String cleanName = guestName.trim();
        boolean conflict = reservations.stream()
                .filter(reservation -> reservation.getTableNum() == num)
                .anyMatch(reservation -> overlapsReservation(reservation, startTime));
        if (conflict) {
            return null;
        }
        int prepayment = getRezervCost();

        Reservation reservation = new Reservation(
                num,
                cleanName,
                startTime,
                prepayment,
                PPM,
                fallCost,
                minFallTime,
                minFreeBack,
                rezervFallMin
        );

        reservations.add(reservation);
        LOGGER.info("Reservation created: table {}, start {}", num, startTime);
        return reservation;
    }

    /** Проверяет, пересекаются ли периоды ожидания двух броней. */
    private boolean overlapsReservation(Reservation reservation, Instant startTime) {
        Instant existingEnd = reservation.getStartTime().plusSeconds(reservation.getRezervFallMin() * 60L);
        Instant newEnd = startTime.plusSeconds(rezervFallMin * 60L);
        boolean startsAfterExisting = startTime.isAfter(existingEnd);
        boolean endsBeforeExisting = newEnd.isBefore(reservation.getStartTime());
        return !startsAfterExisting && !endsBeforeExisting;
    }

    /** Отменяет бронь; на границе срока возврата предоплата удерживается. */
    public CancellationResult cancelReservation(
            int num,
            String guestName,
            Instant startTime,
            Instant currentTime){
        if (guestName == null || guestName.trim().isEmpty() || startTime == null || currentTime == null){
            return CancellationResult.INVALID_REQUEST;
        }
        Reservation reservation = findReservation(num, guestName, startTime);

        if (reservation == null){
            return CancellationResult.NOT_FOUND;
        }
        reservations.remove(reservation);

        Instant refundDeadline = reservation.getStartTime().minusSeconds(reservation.getMinFreeBack() * 60L);
        if (!currentTime.isBefore(refundDeadline)) {
            retainedPrepayments += reservation.getPrepayment();
            return CancellationResult.NOT_REFUNDED;
        }

        return CancellationResult.REFUNDED;
    }

    /** Начинает визит по брони с сохранением её тарифа и предоплаты. */
    public boolean seatByReservation(int num, String guestName,
                                     Instant startTime, Instant currentTime){
        if (currentTime == null || startTime == null
                || guestName == null || guestName.trim().isEmpty()){
            return false;
        }

        Reservation reservation = findReservation(num, guestName, startTime);
        if (reservation == null){
            return false;
        }

        if (reservation.isExpired(currentTime)){
            reservations.remove(reservation);
            retainedPrepayments += reservation.getPrepayment();
            return false;
        }

        Table table = findTable(num);
        if (table == null){
            return false;
        }

        boolean seated = table.occupy(reservation.getGuestName(), currentTime,
                reservation.getPPM(), reservation.getFallCost(),
                reservation.getMinFallTime(), reservation.getPrepayment());

        if (!seated){
            return false;
        }

        reservations.remove(reservation);
        return true;
    }

    /** Удаляет просроченные брони, однократно учитывая предоплату в выручке. */
    public int cleanupExpiredReservations(Instant currentTime){
        if (currentTime == null){
            return 0;
        }
        ArrayList<Reservation> expired = reservations.stream()
                .filter(reservation -> reservation.isExpired(currentTime))
                .collect(Collectors.toCollection(ArrayList::new));
        long retained = expired.stream()
                .mapToLong(reservation -> reservation.getPrepayment())
                .sum();
        retainedPrepayments += retained;
        reservations.removeAll(expired);
        if (!expired.isEmpty()) {
            LOGGER.info("Expired reservations removed: {}", expired.size());
        }
        return expired.size();
    }

    /** Возвращает отдельный список броней столика по времени начала или null при неверном номере. */
    public ArrayList<Reservation> getTableReservations(int num){
        if (findTable(num) == null){
            return null;
        }
        return reservations.stream()
                .filter(reservation -> reservation.getTableNum() == num)
                .sorted(Comparator.comparing(reservation -> reservation.getStartTime()))
                .collect(Collectors.toCollection(ArrayList::new));
    }

    /** Задаёт положительную цену минуты для новых визитов и броней. */
    public boolean setPPM(int value){
        if (value <= 0 || (long) value * rezervFallMin * 2 > Integer.MAX_VALUE){
            return false;
        }else{
            PPM = value;
            return true;
        }
    }
    /** Задаёт положительный предел стоимости цикла для новых визитов. */
    public boolean setFallCost(int value) {
        if (value <= 0) {
            return false;
        } else {
            fallCost = value;
            return true;
        }
    }
    /** Задаёт положительную длительность расчётного цикла. */
    public boolean setMinFallTime(int value) {
        if (value <= 0) {
            return false;
        } else {
            minFallTime = value;
            return true;
        }
    }

    /** Задаёт неотрицательный срок бесплатной отмены брони. */
    public boolean setMinFreeBack(int value){
        if (value < 0) {
            return false;
        } else {
            minFreeBack = value;
            return true;
        }
    }

    /** Задаёт неотрицательное время ожидания гостя по брони. */
    public boolean setRezervFallMin(int value){
        if (value < 0 || (long) PPM * value * 2 > Integer.MAX_VALUE) {
            return false;
        } else {
            rezervFallMin = value;
            return true;
        }
    }

    /** Проверяет и атомарно применяет все настройки без промежуточного изменения тарифа. */
    public boolean configure(int ppm, int cycleCost, int cycleMinutes, int refundMinutes, int lateMinutes) {
        if (ppm <= 0 || cycleCost <= 0 || cycleMinutes <= 0
                || refundMinutes < 0 || lateMinutes < 0
                || (long) ppm * lateMinutes * 2 > Integer.MAX_VALUE) {
            return false;
        }
        PPM = ppm;
        fallCost = cycleCost;
        minFallTime = cycleMinutes;
        minFreeBack = refundMinutes;
        rezervFallMin = lateMinutes;
        LOGGER.info("Settings updated: {} rub/min, cycle {} min, cap {} rub", ppm, cycleMinutes, cycleCost);
        return true;
    }

}
