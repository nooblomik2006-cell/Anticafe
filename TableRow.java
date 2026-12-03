/** Подготовленные для отображения данные столика.
 * @param number номер столика
 * @param status состояние столика
 * @param guest имя гостя для отображения
 * @param minutes отображаемая длительность визита
 * @param price отображаемая стоимость визита
 */
public record TableRow(String number, String status, String guest, String minutes, String price) {
}
