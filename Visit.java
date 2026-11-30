/** Неизменяемая запись о завершённом визите и его полной стоимости. */
public class Visit {
    private final int tableNum;
    private final int durationMinutes;
    private final int totalRubles;
    private final String guestName;
    /** Сохраняет номер столика, длительность, стоимость и имя гостя. */
    public Visit(int tableNum, int durationMinutes, int totalRubles, String guestName){
        this.tableNum = tableNum;
        this.durationMinutes = durationMinutes;
        this.totalRubles = totalRubles;
        this.guestName = guestName;
    }

    /** Возвращает номер столика завершённого визита. */
    public int getTableNum() {
        return tableNum;
    }

    /** Возвращает длительность в полных минутах. */
    public int getDurationMinutes() {
        return durationMinutes;
    }

    /** Возвращает полную стоимость визита с учётом предоплаты. */
    public int getTotalRubles() {
        return totalRubles;
    }

    /** Возвращает имя гостя. */
    public String getGuestName() {
        return guestName;
    }
}
