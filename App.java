import java.io.File;
import java.io.IOException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.OptionalLong;

import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ComboBox;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.PasswordField;
import javafx.scene.control.TextField;
import javafx.scene.control.TextInputDialog;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.RowConstraints;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;
import javafx.stage.Stage;
import javafx.util.Duration;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/** Панель администратора: схема зала, текущие визиты, брони и архив. */
public class App extends Application {
    private static final Logger LOGGER = LogManager.getLogger(App.class);
    private static final DateTimeFormatter TIME_FORMAT =
            DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm")
                    .withZone(ZoneId.systemDefault());

    private final Anticafe cafe = new Anticafe();
    private final GridPane tableGrid = new GridPane();
    private final Label tariffLabel = new Label();
    private final Label selectedLabel = new Label("Столик не выбран");
    private final VBox reservationPanel = new VBox(8);
    private final Image tableImage = new Image(App.class.getResource("/Table.png").toExternalForm());
    private final Label totalLabel = new Label();
    private final StackPane[] visualTables = new StackPane[Anticafe.TABLE_COUNT + 1];
    private final Label[] guestLabels = new Label[Anticafe.TABLE_COUNT + 1];
    private final Label[] minutesLabels = new Label[Anticafe.TABLE_COUNT + 1];
    private final Label[] priceLabels = new Label[Anticafe.TABLE_COUNT + 1];
    private OptionalInt selectedTable = OptionalInt.empty();
    private Timeline refreshTimer;

    /** Создаёт окно администратора после проверки пароля.
     * @param stage основное окно приложения
     */
    @Override
    public void start(Stage stage) {
        Platform.setImplicitExit(false);
        Thread.currentThread().setUncaughtExceptionHandler((thread, error) -> {
            LOGGER.error("Unexpected application error", error);
            showMessage(Alert.AlertType.ERROR, "Ошибка операции",
                    "Не удалось выполнить операцию. Подробности записаны в logs/anticafe.log.");
        });
        if (!authenticate()) {
            Platform.exit();
            return;
        }

        BorderPane root = new BorderPane();
        root.setPadding(new Insets(16));
        root.setStyle("-fx-background-color: #f3ead8;");

        tariffLabel.setStyle("-fx-font-size: 16px; -fx-font-weight: bold;"
                + "-fx-text-fill: #4a2c20;");
        selectedLabel.setStyle("-fx-font-size: 14px; -fx-text-fill: #4a2c20;");

        HBox header = new HBox(20, new Label("АНТИКАФЕ"), tariffLabel);
        header.setAlignment(Pos.CENTER_LEFT);
        header.setPadding(new Insets(0, 0, 12, 0));
        root.setTop(header);

        configureTableGrid();
        root.setCenter(tableGrid);

        reservationPanel.setPrefWidth(270);
        reservationPanel.setPadding(new Insets(12));
        reservationPanel.setStyle("-fx-background-color: #fffaf0;"
                + "-fx-background-radius: 10; -fx-border-color: #c9a66b;"
                + "-fx-border-radius: 10; -fx-border-width: 1;");
        root.setRight(reservationPanel);
        root.setBottom(createActions());

        refreshTables();
        refreshReservationPanel();
        refreshTimer = new Timeline(new KeyFrame(Duration.seconds(1),
                event -> refreshTables()));
        refreshTimer.setCycleCount(Timeline.INDEFINITE);
        refreshTimer.play();

        stage.setTitle("Система администрирования антикафе");
        stage.setMinWidth(900);
        stage.setMinHeight(650);
        stage.setScene(new Scene(root, 1200, 800));
        stage.show();
        Platform.setImplicitExit(true);
    }

    /** Настраивает сетку из пяти столбцов и двух строк для десяти столиков. */
    private void configureTableGrid() {
        tableGrid.setAlignment(Pos.CENTER);
        tableGrid.setStyle("-fx-background-color: #fffaf0;"
                + "-fx-background-radius: 10; -fx-padding: 18;");
        tableGrid.setHgap(18);
        tableGrid.setVgap(18);
        tableGrid.setMaxSize(Double.MAX_VALUE, Double.MAX_VALUE);
        tableGrid.setMinSize(0, 0);

        for (int i = 0; i < 5; i++) {
            ColumnConstraints column = new ColumnConstraints();
            column.setPercentWidth(20);
            column.setHgrow(Priority.ALWAYS);
            tableGrid.getColumnConstraints().add(column);
        }
        for (int i = 0; i < 2; i++) {
            RowConstraints row = new RowConstraints();
            row.setPercentHeight(50);
            row.setVgrow(Priority.ALWAYS);
            tableGrid.getRowConstraints().add(row);
        }
    }

    /** Создаёт панель действий и связывает кнопки с операциями администратора. */
    private VBox createActions() {
        Button seatButton = new Button("Посадить");
        Button finishButton = new Button("Завершить визит");
        Button reservationButton = new Button("Создать бронь");
        Button cancelButton = new Button("Отменить бронь");
        Button statisticsButton = new Button("Статистика");
        Button settingsButton = new Button("Настройки");
        Button seatReservationButton = new Button("Посадить по брони");
        Button saveButton = new Button("Сохранить архив");
        Button loadButton = new Button("Открыть архив");

        seatButton.setOnAction(event -> seatSelectedGuest());
        finishButton.setOnAction(event -> finishSelectedVisit());
        reservationButton.setOnAction(event -> createSelectedReservation());
        cancelButton.setOnAction(event -> cancelSelectedReservation());
        statisticsButton.setOnAction(event -> showStatistics());
        settingsButton.setOnAction(event -> changeSettings());
        seatReservationButton.setOnAction(event -> seatSelectedReservation());
        saveButton.setOnAction(event -> archiveOperation(true));
        loadButton.setOnAction(event -> archiveOperation(false));

        FlowPane actions = new FlowPane(8, 8, seatButton, finishButton, reservationButton,
                seatReservationButton, cancelButton, statisticsButton, settingsButton,
                saveButton, loadButton);
        actions.setPrefWrapLength(900);
        actions.setPadding(new Insets(12, 0, 0, 0));

        return new VBox(8, selectedLabel, totalLabel, actions);
    }

    /** Добавляет единицу измерения только к присутствующему значению. */
    private String formatMeasure(OptionalInt value, String unit) {
        return value.isPresent() ? value.getAsInt() + unit : "";
    }

    private String formatMeasure(OptionalLong value, String unit) {
        return value.isPresent() ? value.getAsLong() + unit : "";
    }

    /** Обновляет данные столиков, общую сумму и удаляет просроченные брони. */
    private void refreshTables() {
        tariffLabel.setText("Тариф: " + cafe.getTariff().pricePerMinute() + " руб./мин");

        if (tableGrid.getChildren().isEmpty()) {
            for (int i = 1; i <= Anticafe.TABLE_COUNT; i++) {
                int column = (i - 1) % 5;
                int row = (i - 1) / 5;
                tableGrid.add(createTableView(i), column, row);
            }
        }

        Instant now = Instant.now();
        if (cafe.cleanupExpiredReservations(now) > 0) refreshReservationPanel();
        for (int i = 1; i <= Anticafe.TABLE_COUNT; i++) {
            boolean free = cafe.isTableFree(i);
            TableRow row = describeTable(i, now, free);
            guestLabels[i].setText(row.guest());
            minutesLabels[i].setText(row.minutes());
            priceLabels[i].setText(row.price());
            visualTables[i].setStyle(getTableStyle(i, free));
        }
        totalLabel.setText("Все текущие визиты: " + cafe.getTotalCurrentPrice(now) + " руб.");
    }

    /** Подготавливает подписи карточки по состоянию столика на один момент времени. */
    private TableRow describeTable(int tableNumber, Instant now, boolean free) {
        String status = free ? "Свободен" : "Занят";
        return new TableRow("Столик " + tableNumber, status, cafe.getGuestName(tableNumber).orElse(status),
                formatMeasure(cafe.getCurrentMinutes(tableNumber, now), " мин"),
                formatMeasure(cafe.getCurrentPrice(tableNumber, now), " руб."));
    }

    /** Создаёт интерактивную карточку столика и связывает размеры изображения. */
    private StackPane createTableView(int number) {
        boolean free = cafe.isTableFree(number);
        TableRow row = describeTable(number, Instant.now(), free);

        ImageView imageView = new ImageView(tableImage);
        imageView.setPreserveRatio(true);

        Label numberLabel = new Label(row.number());
        Label guestLabel = new Label(row.guest());
        Label minutesLabel = new Label(row.minutes());
        Label priceLabel = new Label(row.price());
        guestLabels[number] = guestLabel;
        minutesLabels[number] = minutesLabel;
        priceLabels[number] = priceLabel;
        VBox info = new VBox(2, numberLabel, guestLabel, minutesLabel, priceLabel);
        info.setAlignment(Pos.CENTER);
        String textStyle = "-fx-text-fill: #fff8e7; -fx-font-weight: bold;"
                + "-fx-effect: dropshadow(gaussian, rgba(45,25,15,0.95), 3, 0.8, 0, 1);";
        numberLabel.setStyle(textStyle);
        guestLabel.setStyle(textStyle);
        minutesLabel.setStyle(textStyle);
        priceLabel.setStyle(textStyle);
        info.setStyle("-fx-background-color: transparent; -fx-padding: 5;");

        StackPane result = new StackPane(imageView, info);
        visualTables[number] = result;
        result.setPadding(new Insets(4));
        result.setMaxSize(Double.MAX_VALUE, Double.MAX_VALUE);
        result.setMinSize(0, 0);
        imageView.fitWidthProperty().bind(result.widthProperty().multiply(0.82));
        imageView.fitHeightProperty().bind(result.heightProperty().multiply(0.82));
        result.setStyle(getTableStyle(number, free));
        result.setOnMouseClicked(event -> {
            selectedTable = OptionalInt.of(number);
            selectedLabel.setText("Выбран столик № " + number);
            refreshTables();
            refreshReservationPanel();
        });
        return result;
    }

    /** Выбирает оформление свободного, занятого или выбранного столика. */
    private String getTableStyle(int number, boolean free) {
        if (selectedTable.isPresent() && number == selectedTable.getAsInt()) {
            return "-fx-border-color: #d49a2a; -fx-border-width: 5;"
                    + "-fx-border-radius: 8; -fx-background-color: #fff1bf;";
        }
        return free
                ? "-fx-border-color: #2a9d8f; -fx-border-width: 2;"
                : "-fx-border-color: #c96b45; -fx-border-width: 2;";
    }

    /** Проверяет пароль администратора, возвращая false при отмене или ошибке. */
    private boolean authenticate() {
        Dialog<String> dialog = new Dialog<>();
        dialog.setTitle("Вход администратора");
        dialog.setHeaderText("Вход в панель управления антикафе");

        PasswordField passwordField = new PasswordField();
        passwordField.setPromptText("Пароль");
        VBox content = new VBox(8,
                new Label("Введите пароль администратора:"), passwordField);
        content.setPadding(new Insets(10));
        dialog.getDialogPane().setContent(content);
        dialog.getDialogPane().getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);
        dialog.setResultConverter(button -> button == ButtonType.OK
                ? passwordField.getText() : null);

        String password = dialog.showAndWait().orElse(null);
        if ("1234".equals(password)) {
            return true;
        }
        if (password != null) {
            showMessage(Alert.AlertType.ERROR, "Ошибка входа",
                    "Неверный пароль администратора.");
        }
        return false;
    }

    /** Проверяет выбор столика и объясняет пользователю, если он отсутствует. */
    private boolean hasSelectedTable() {
        if (selectedTable.isEmpty()) {
            showMessage(Alert.AlertType.INFORMATION, "Столик не выбран",
                    "Сначала выберите столик на схеме.");
            return false;
        }
        return true;
    }

    /** Показывает упорядоченные брони выбранного столика. */
    private void refreshReservationPanel() {
        reservationPanel.getChildren().clear();
        Label title = new Label("Будущие брони");
        title.setStyle("-fx-font-size: 16px; -fx-font-weight: bold;"
                + "-fx-text-fill: #4a2c20;");
        reservationPanel.getChildren().add(title);

        if (selectedTable.isEmpty()) {
            reservationPanel.getChildren().add(new Label("Выберите столик"));
            return;
        }

        Label tableLabel = new Label("Столик № " + selectedTable.getAsInt());
        tableLabel.setStyle("-fx-font-weight: bold; -fx-text-fill: #4a2c20;");
        reservationPanel.getChildren().add(tableLabel);

        List<Reservation> reservations = cafe.getTableReservations(selectedTable.getAsInt());
        if (reservations.isEmpty()) {
            reservationPanel.getChildren().add(new Label("Броней нет"));
            return;
        }

        for (Reservation reservation : reservations) {
            Label reservationLabel = new Label(
                    reservation.guestName() + "\n"
                            + TIME_FORMAT.format(reservation.startTime())
                            + "\nПредоплата: " + reservation.prepayment() + " руб.");
            reservationLabel.setWrapText(true);
            reservationLabel.setMaxWidth(240);
            reservationLabel.setStyle("-fx-background-color: #f3ead8;"
                    + "-fx-background-radius: 6; -fx-padding: 7;"
                    + "-fx-text-fill: #4a2c20;");
            reservationPanel.getChildren().add(reservationLabel);
        }
    }

    /** Запрашивает непустой текст; отмена или пустая строка дают пустой Optional. */
    private Optional<String> ask(String title, String prompt) {
        TextInputDialog dialog = new TextInputDialog();
        dialog.setTitle(title);
        dialog.setHeaderText(null);
        dialog.setContentText(prompt);
        return dialog.showAndWait().map(String::trim).filter(value -> !value.isEmpty());
    }

    /** Запрашивает имя и начинает обычный визит на выбранном столике. */
    private void seatSelectedGuest() {
        if (!hasSelectedTable()) return;
        if (!cafe.isTableFree(selectedTable.getAsInt())) {
            showMessage(Alert.AlertType.WARNING, "Столик занят", "Выберите свободный столик.");
            return;
        }
        Optional<String> guest = ask("Посадка гостя", "Имя гостя:");
        if (guest.isPresent() && cafe.seatGuest(selectedTable.getAsInt(), Instant.now(), guest.get())) {
            refreshTables();
        }
    }

    /** Завершает выбранный визит и показывает его полную стоимость. */
    private void finishSelectedVisit() {
        if (!hasSelectedTable()) return;
        Optional<Visit> visit = cafe.finishVisit(selectedTable.getAsInt(), Instant.now());
        if (visit.isEmpty()) {
            showMessage(Alert.AlertType.WARNING, "Невозможно завершить",
                    "На выбранном столике нет активного визита.");
        } else {
            showMessage(Alert.AlertType.INFORMATION, "Визит завершён",
                    "Стоимость визита с учётом предоплаты: " + visit.orElseThrow().totalRubles() + " руб.");
            refreshTables();
        }
    }

    /** Запрашивает дату и время новой брони с обработкой неверного ввода. */
    private void createSelectedReservation() {
        if (!hasSelectedTable()) return;
        Optional<String> guest = ask("Создание брони", "Имя гостя:");
        if (guest.isEmpty()) return;

        DatePicker datePicker = new DatePicker(LocalDate.now());
        datePicker.setPromptText("дд.MM.гггг");
        TextField timeField = new TextField("18:00:00");
        timeField.setPromptText("чч:мм:сс");
        VBox content = new VBox(8,
                new Label("Дата начала (дд.MM.гггг):"), datePicker,
                new Label("Время начала (чч:мм:сс):"), timeField);
        content.setPadding(new Insets(10));
        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.setTitle("Время брони");
        dialog.setHeaderText("Выберите или введите дату и время");
        dialog.getDialogPane().setContent(content);
        dialog.getDialogPane().getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);
        if (dialog.showAndWait().orElse(ButtonType.CANCEL) != ButtonType.OK) return;

        try {
            LocalDate date = datePicker.getValue();
            LocalTime time = LocalTime.parse(timeField.getText().trim(),
                    DateTimeFormatter.ofPattern("HH:mm:ss"));
            Instant startTime = LocalDateTime.of(date, time)
                    .atZone(ZoneId.systemDefault()).toInstant();
            Optional<Reservation> created = cafe.createReservation(selectedTable.getAsInt(), guest.get(),
                    startTime, Instant.now());
            if (created.isEmpty()) {
                showMessage(Alert.AlertType.WARNING, "Бронь не создана",
                        "Укажите будущее время без пересечения с периодом ожидания другой брони.");
            } else {
                Reservation reservation = created.orElseThrow();
                showMessage(Alert.AlertType.INFORMATION, "Бронь создана",
                        "Начало: " + TIME_FORMAT.format(reservation.startTime())
                                + "\nПредоплата: " + reservation.prepayment() + " руб.");
                refreshReservationPanel();
            }
        } catch (DateTimeParseException | NullPointerException exception) {
            showMessage(Alert.AlertType.ERROR, "Ошибка даты или времени",
                    "Используйте форматы дд.MM.гггг и чч:мм:сс.");
        }
    }

    /** Предлагает выбрать бронь и показывает результат возврата предоплаты. */
    private void cancelSelectedReservation() {
        if (!hasSelectedTable()) return;
        List<Reservation> reservations = cafe.getTableReservations(selectedTable.getAsInt());
        if (reservations.isEmpty()) {
            showMessage(Alert.AlertType.INFORMATION, "Броней нет", "Для этого столика нет будущих броней.");
            return;
        }

        ListView<String> reservationList = new ListView<>();
        for (Reservation reservation : reservations) {
            reservationList.getItems().add(
                    reservation.guestName() + " — "
                            + TIME_FORMAT.format(reservation.startTime())
                            + " — предоплата " + reservation.prepayment() + " руб."
            );
        }
        reservationList.getSelectionModel().selectFirst();

        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.setTitle("Отмена брони");
        dialog.setHeaderText("Выберите бронь столика № " + selectedTable.getAsInt());
        dialog.getDialogPane().setContent(reservationList);
        dialog.getDialogPane().setPrefWidth(520);
        dialog.getDialogPane().setPrefHeight(260);
        dialog.getDialogPane().getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);
        ButtonType resultButton = dialog.showAndWait().orElse(ButtonType.CANCEL);
        if (resultButton != ButtonType.OK) return;

        int selectedIndex = reservationList.getSelectionModel().getSelectedIndex();
        if (selectedIndex < 0) {
            showMessage(Alert.AlertType.WARNING, "Бронь не выбрана",
                    "Выберите бронь в списке.");
            return;
        }

        Reservation reservation = reservations.get(selectedIndex);
        CancellationResult result = cafe.cancelReservation(selectedTable.getAsInt(),
                reservation.guestName(), reservation.startTime(), Instant.now());
        showMessage(Alert.AlertType.INFORMATION, "Отмена брони",
                switch (result) {
                    case REFUNDED -> "Предоплата возвращена.";
                    case NOT_REFUNDED -> "Предоплата удержана.";
                    case NOT_FOUND -> "Бронь уже отсутствует.";
                    case INVALID_REQUEST -> "Не удалось отменить бронь: неполные данные.";
                });
        refreshTables();
        refreshReservationPanel();
    }

    /** Показывает всю архивную статистику из задания и текущую общую сумму. */
    private void showStatistics() {
        showMessage(Alert.AlertType.INFORMATION, "Статистика",
                "Посещений: " + cafe.getVisitCount()
                        + "\nВыручка: " + cafe.getTotalRevenue() + " руб."
                        + "\nСреднее время: " + String.format(Locale.ROOT, "%.1f", cafe.getAverageVisitMinutes()) + " мин."
                        + "\nЧаще выбирают столики: " + cafe.getMostPopularTables()
                        + "\nБольше всего выручки: " + cafe.getMostProfitableTables()
                        + "\nТекущая сумма: " + cafe.getTotalCurrentPrice(Instant.now()) + " руб.");
    }

    /** Предлагает выбрать бронь и начинает визит по её тарифу. */
    private void seatSelectedReservation() {
        if (!hasSelectedTable()) return;
        List<Reservation> reservations = cafe.getTableReservations(selectedTable.getAsInt());
        if (reservations.isEmpty()) {
            showMessage(Alert.AlertType.INFORMATION, "Броней нет", "Для этого столика нет броней.");
            return;
        }
        ComboBox<Reservation> choice = new ComboBox<>();
        choice.getItems().addAll(reservations);
        choice.setConverter(new javafx.util.StringConverter<Reservation>() {
            /** Форматирует бронь для выбора в списке. */
            @Override
            public String toString(Reservation value) {
                return value == null ? "" : value.guestName() + " — " + TIME_FORMAT.format(value.startTime());
            }
            /** Не преобразует текст: список не допускает текстовый ввод. */
            @Override
            public Reservation fromString(String text) {
                return null;
            }
        });
        choice.getSelectionModel().selectFirst();
        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.setTitle("Посадка по брони");
        dialog.getDialogPane().setContent(choice);
        dialog.getDialogPane().getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);
        if (dialog.showAndWait().orElse(ButtonType.CANCEL) != ButtonType.OK) return;
        Reservation reservation = choice.getValue();
        if (!cafe.seatByReservation(selectedTable.getAsInt(), reservation.guestName(),
                reservation.startTime(), Instant.now())) {
            showMessage(Alert.AlertType.WARNING, "Посадка невозможна", "Столик занят или бронь просрочена.");
        }
        refreshTables();
        refreshReservationPanel();
    }

    /** Сохраняет или загружает архив через диалог выбора файла с обработкой ошибок. */
    private void archiveOperation(boolean save) {
        FileChooser chooser = new FileChooser();
        chooser.setTitle(save ? "Сохранить архив" : "Открыть архив");
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("Архив SQLite", "*.db"));
        File file = save ? chooser.showSaveDialog(tableGrid.getScene().getWindow())
                : chooser.showOpenDialog(tableGrid.getScene().getWindow());
        if (file == null) return;
        if (!save) {
            Alert confirmation = new Alert(Alert.AlertType.CONFIRMATION,
                    "Заменить всё текущее состояние данными из файла: визиты, брони, настройки и статистику? Несохранённые изменения будут потеряны.", ButtonType.OK, ButtonType.CANCEL);
            if (confirmation.showAndWait().orElse(ButtonType.CANCEL) != ButtonType.OK) return;
        }
        try {
            if (save) cafe.saveArchive(file.getAbsolutePath());
            else {
                cafe.loadArchive(file.getAbsolutePath());
                refreshTables();
                refreshReservationPanel();
            }
            showMessage(Alert.AlertType.INFORMATION, "Архив", save ? "Архив сохранён." : "Архив загружен.");
        } catch (IOException exception) {
            LOGGER.error("Archive operation failed: {}", file, exception);
            showMessage(Alert.AlertType.ERROR, "Ошибка архива", exception.getMessage());
        }
    }

    /** Проверяет все значения формы и применяет тарифы для новых визитов. */
    private void changeSettings() {
        TextField pricePerMinuteField = new TextField(String.valueOf(cafe.getTariff().pricePerMinute()));
        TextField cyclePriceCapField = new TextField(String.valueOf(cafe.getTariff().cyclePriceCap()));
        TextField cycleMinutesField = new TextField(String.valueOf(cafe.getTariff().cycleMinutes()));
        TextField refundNoticeMinutesField = new TextField(String.valueOf(cafe.getRefundNoticeMinutes()));
        TextField lateArrivalMinutesField = new TextField(String.valueOf(cafe.getLateArrivalMinutes()));

        GridPane form = new GridPane();
        form.setHgap(10);
        form.setVgap(8);
        form.setPadding(new Insets(10));
        form.addRow(0, new Label("Цена минуты:"), pricePerMinuteField);
        form.addRow(1, new Label("Лимит цикла:"), cyclePriceCapField);
        form.addRow(2, new Label("Длительность цикла, мин:"), cycleMinutesField);
        form.addRow(3, new Label("Возврат до начала, мин:"), refundNoticeMinutesField);
        form.addRow(4, new Label("Ожидание опоздания, мин:"), lateArrivalMinutesField);

        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.setTitle("Настройки антикафе");
        dialog.setHeaderText("Изменение тарифов и правил бронирования");
        dialog.getDialogPane().setContent(form);
        dialog.getDialogPane().getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);
        if (dialog.showAndWait().orElse(ButtonType.CANCEL) != ButtonType.OK) return;

        try {
            int pricePerMinute = Integer.parseInt(pricePerMinuteField.getText().trim());
            int cyclePriceCap = Integer.parseInt(cyclePriceCapField.getText().trim());
            int cycleMinutes = Integer.parseInt(cycleMinutesField.getText().trim());
            int refundNoticeMinutes = Integer.parseInt(refundNoticeMinutesField.getText().trim());
            int lateArrivalMinutes = Integer.parseInt(lateArrivalMinutesField.getText().trim());
            if (!cafe.configure(pricePerMinute, cyclePriceCap, cycleMinutes, refundNoticeMinutes, lateArrivalMinutes)) {
                showMessage(Alert.AlertType.WARNING, "Ошибка настроек",
                        "Цена, лимит и цикл должны быть положительными; сроки — неотрицательными. "
                                + "Предоплата не должна превышать " + Integer.MAX_VALUE + " руб.");
                return;
            }

            refreshTables();
        } catch (NumberFormatException exception) {
            showMessage(Alert.AlertType.ERROR, "Ошибка ввода",
                    "Все поля должны содержать целые числа.");
        }
    }

    /** Показывает модальное сообщение указанного типа. */
    private void showMessage(Alert.AlertType type, String title, String text) {
        Alert alert = new Alert(type);
        alert.setTitle(title);
        alert.setHeaderText(null);
        alert.setContentText(text);
        alert.showAndWait();
    }

    /** Останавливает таймер обновления при завершении приложения. */
    @Override
    public void stop() {
        if (refreshTimer != null) {
            refreshTimer.stop();
        }
    }
}
