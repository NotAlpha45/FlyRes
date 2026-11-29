package com.flyres.ui.component;

import com.flyres.domain.booking.PaymentRecord;
import java.time.LocalDateTime;
import java.util.List;
import java.util.function.Function;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.scene.control.Label;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;

/**
 * Reusable table of a customer's payment records: booking code, flight, amount, card (last 4 digits only),
 * a Paid/Refunded badge and the paid and refunded times. Rows keep the order they are given (newest first).
 */
public final class PaymentRecordTable extends TableView<PaymentRecord> {

    public PaymentRecordTable() {
        getStyleClass().addAll("data-table", "payment-table");
        setColumnResizePolicy(CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        getColumns().addAll(List.of(
                column("Code", 72, PaymentRecord::confirmationCode),
                column("Flight", 64, PaymentRecord::flightNumber),
                numericColumn("Amount", 80, payment -> Formats.money(payment.amountCents())),
                column("Card", 80, payment -> "•••• " + payment.cardLast4()),
                statusColumn(),
                column("Paid", 128, payment -> Formats.dateTime(payment.paidAt())),
                column("Refunded", 128, payment -> dateTimeOrDash(payment.refundedAt()))));
        setEmptyMessage("No payments to show.");
    }

    /** Shows {@code message} instead of an empty table. */
    public void setEmptyMessage(String message) {
        Label placeholder = new Label(message);
        placeholder.getStyleClass().add("empty-state");
        placeholder.setWrapText(true);
        setPlaceholder(placeholder);
    }

    /** A "Paid" or "Refunded" badge, styled by {@code flyres.css}. */
    public static Label statusBadge(PaymentRecord payment) {
        Label badge = new Label(payment.isRefunded() ? "Refunded" : "Paid");
        badge.getStyleClass().addAll("status-badge", payment.isRefunded() ? "status-refunded" : "status-paid");
        return badge;
    }

    private static String dateTimeOrDash(LocalDateTime at) {
        return at == null ? "—" : Formats.dateTime(at);
    }

    private static TableColumn<PaymentRecord, PaymentRecord> statusColumn() {
        TableColumn<PaymentRecord, PaymentRecord> column = new TableColumn<>("Status");
        column.setMinWidth(96);
        column.setSortable(false);
        column.setReorderable(false);
        column.setCellValueFactory(cell -> new ReadOnlyObjectWrapper<>(cell.getValue()));
        column.setCellFactory(unused -> new TableCell<>() {
            @Override
            protected void updateItem(PaymentRecord item, boolean empty) {
                super.updateItem(item, empty);
                setGraphic(empty || item == null ? null : statusBadge(item));
            }
        });
        return column;
    }

    private static TableColumn<PaymentRecord, String> column(String title, double minWidth,
                                                             Function<PaymentRecord, String> text) {
        TableColumn<PaymentRecord, String> column = new TableColumn<>(title);
        column.setMinWidth(minWidth);
        column.setSortable(false);
        column.setReorderable(false);
        column.setCellValueFactory(cell -> new ReadOnlyStringWrapper(text.apply(cell.getValue())));
        return column;
    }

    private static TableColumn<PaymentRecord, String> numericColumn(String title, double minWidth,
                                                                    Function<PaymentRecord, String> text) {
        TableColumn<PaymentRecord, String> column = column(title, minWidth, text);
        column.getStyleClass().add("numeric");
        return column;
    }
}
