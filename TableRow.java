/** Строка представления столика для возможного табличного интерфейса. */
public class TableRow {
    private final String number;
    private final String status;
    private final String guest;
    private final String minutes;
    private final String price;

    /** Создаёт строку из подготовленных для отображения значений. */
    public TableRow(String number, String status, String guest,
                    String minutes, String price) {
        this.number = number;
        this.status = status;
        this.guest = guest;
        this.minutes = minutes;
        this.price = price;
    }

    /** Возвращает отображаемый номер столика. */
    public String getNumber() {
        return number;
    }

    /** Возвращает отображаемый статус столика. */
    public String getStatus() {
        return status;
    }

    /** Возвращает отображаемое имя гостя. */
    public String getGuest() {
        return guest;
    }

    /** Возвращает отображаемую длительность. */
    public String getMinutes() {
        return minutes;
    }

    /** Возвращает отображаемую стоимость. */
    public String getPrice() {
        return price;
    }
}
