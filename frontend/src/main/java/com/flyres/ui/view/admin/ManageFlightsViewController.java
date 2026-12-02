package com.flyres.ui.view.admin;

import static com.flyres.control.FlightManagementController.FROM;
import static com.flyres.control.FlightManagementController.TO;

import com.flyres.common.exception.AccessDeniedException;
import com.flyres.common.exception.BookingException;
import com.flyres.common.exception.NotFoundException;
import com.flyres.common.exception.ValidationException;
import com.flyres.domain.booking.ArchiveImpact;
import com.flyres.domain.flight.Flight;
import com.flyres.domain.flight.FlightStatus;
import com.flyres.domain.flight.FlightStatusFilter;
import com.flyres.domain.flight.FlightSummary;
import com.flyres.ui.component.ConfirmDialog;
import com.flyres.ui.component.Formats;
import com.flyres.ui.component.FlightTable;
import com.flyres.ui.component.FormValidator;
import com.flyres.ui.component.Toasts;
import com.flyres.ui.navigation.ViewContext;
import com.flyres.ui.navigation.ViewId;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.fxml.FXML;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Label;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.util.StringConverter;

/**
 * &lt;&lt;boundary&gt;&gt; The administrator's Flights screen. Show calls
 * {@code FlightManagementController.listFlights} once; New flight and Edit open the flight form. Departed and
 * archived flights are listed with their status but have no Edit button (the control refuses them anyway).
 */
public class ManageFlightsViewController {

    /** The default range: today and the next 30 days. */
    private static final int DEFAULT_DAYS = 30;

    private static final Map<FlightStatusFilter, String> FILTER_NAMES = Map.of(
            FlightStatusFilter.SCHEDULED, "Scheduled",
            FlightStatusFilter.DEPARTED, "Departed",
            FlightStatusFilter.ARCHIVED, "Archived",
            FlightStatusFilter.ALL, "All");

    @FXML
    private DatePicker fromPicker;
    @FXML
    private Label fromError;
    @FXML
    private DatePicker toPicker;
    @FXML
    private Label toError;
    @FXML
    private ComboBox<FlightStatusFilter> statusBox;
    @FXML
    private Label resultsTitle;
    @FXML
    private FlightTable flightTable;

    private final ViewContext context;
    private FormValidator form;

    public ManageFlightsViewController(ViewContext context) {
        this.context = context;
    }

    @FXML
    private void initialize() {
        form = new FormValidator()
                .field(FROM, fromPicker, fromError)
                .field(TO, toPicker, toError);
        statusBox.getItems().setAll(FlightStatusFilter.ALL, FlightStatusFilter.SCHEDULED,
                FlightStatusFilter.DEPARTED, FlightStatusFilter.ARCHIVED);
        statusBox.setConverter(new StringConverter<>() {
            @Override
            public String toString(FlightStatusFilter filter) {
                return filter == null ? "" : FILTER_NAMES.get(filter);
            }

            @Override
            public FlightStatusFilter fromString(String text) {
                throw new UnsupportedOperationException("The status picker is not editable");
            }
        });
        statusBox.setValue(FlightStatusFilter.ALL);
        LocalDate today = LocalDate.now();
        fromPicker.setValue(today);
        toPicker.setValue(today.plusDays(DEFAULT_DAYS));
        fromPicker.valueProperty().addListener((observable, oldValue, newValue) -> form.clearErrors());
        toPicker.valueProperty().addListener((observable, oldValue, newValue) -> form.clearErrors());

        flightTable.addLoadColumn();
        flightTable.getColumns().add(statusColumn());
        flightTable.getColumns().add(editColumn());
        flightTable.getColumns().add(removeColumn());
        flightTable.setEmptyMessage("No flights match these filters.");

        onShow();
    }

    /** Shows the flights for these filters, e.g. when coming back from the flight form. */
    public void restore(LocalDate from, LocalDate to, FlightStatusFilter status) {
        fromPicker.setValue(from);
        toPicker.setValue(to);
        statusBox.setValue(status);
        onShow();
    }

    @FXML
    private void onShow() {
        form.clearErrors();
        List<FlightSummary> found;
        try {
            found = context.backend().flightManagement().listFlights(context.session().requireUser(),
                    fromPicker.getValue(), toPicker.getValue(), statusBox.getValue());
        } catch (ValidationException e) {
            e.getFieldErrors().forEach(form::showError);
            form.focusFirstError();
            return;
        } catch (AccessDeniedException e) {
            Toasts.error(flightTable, e.getMessage());
            return;
        }
        flightTable.getItems().setAll(found);
        resultsTitle.setText(found.size() + (found.size() == 1 ? " flight" : " flights"));
    }

    @FXML
    private void onNewFlight() {
        FlightFormViewController flightForm = context.router().goTo(ViewId.FLIGHT_FORM);
        flightForm.newFlight(fromPicker.getValue(), toPicker.getValue(), statusBox.getValue());
    }

    private void edit(FlightSummary summary) {
        FlightFormViewController flightForm = context.router().goTo(ViewId.FLIGHT_EDIT);
        flightForm.editFlight(summary, fromPicker.getValue(), toPicker.getValue(), statusBox.getValue());
    }

    /** Display only: Departed is derived from the departure time, exactly like the control does. */
    private static String statusText(Flight flight) {
        if (flight.getStatus() == FlightStatus.ARCHIVED) {
            return "Archived";
        }
        return flight.isDeparted(Clock.systemDefaultZone()) ? "Departed" : "Scheduled";
    }

    private static String statusStyle(String text) {
        return switch (text) {
            case "Archived" -> "status-cancelled";
            case "Departed" -> "status-completed";
            default -> "status-confirmed";
        };
    }

    private TableColumn<FlightSummary, FlightSummary> statusColumn() {
        TableColumn<FlightSummary, FlightSummary> column = new TableColumn<>("Status");
        column.setMinWidth(96);
        column.setSortable(false);
        column.setReorderable(false);
        column.setCellValueFactory(cell -> new ReadOnlyObjectWrapper<>(cell.getValue()));
        column.setCellFactory(unused -> new TableCell<>() {
            @Override
            protected void updateItem(FlightSummary item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setGraphic(null);
                    return;
                }
                String text = statusText(item.flight());
                Label badge = new Label(text);
                badge.getStyleClass().addAll("status-badge", statusStyle(text));
                setGraphic(badge);
            }
        });
        return column;
    }

    private void remove(FlightSummary summary) {
        Flight flight = summary.flight();
        try {
            ArchiveImpact impact = context.backend().flightManagement()
                    .previewArchive(context.session().requireUser(), flight.getId());
            String status = statusText(flight);
            String message;
            if ("Departed".equals(status)) {
                message = "This flight has already departed. Removing it will archive the flight; existing trips and payments will not be changed.";
            } else if (impact.reservationsToCancel() == 0) {
                message = "No passengers are booked.";
            } else {
                String reservations = impact.reservationsToCancel() == 1
                        ? "1 reservation will be" : impact.reservationsToCancel() + " reservations will be";
                message = reservations + " cancelled and fully refunded ("
                        + Formats.money(impact.refundTotalCents()) + "). This can't be undone.";
            }
            String title = "Remove " + flight.getFlightNumber() + " "
                    + flight.getRoute().origin().code() + " → " + flight.getRoute().destination().code()
                    + " on " + Formats.dateTime(flight.getDepartureTime()) + "?";
            if (!ConfirmDialog.show(flightTable, title, message, "Remove flight")) {
                return;
            }

            ArchiveImpact archived = context.backend().flightManagement()
                    .archiveFlight(context.session().requireUser(), flight.getId());
            if ("Departed".equals(status)) {
                Toasts.success(flightTable, flight.getFlightNumber() + " removed. Existing trips unchanged.");
            } else if (archived.reservationsToCancel() == 0) {
                Toasts.success(flightTable, flight.getFlightNumber() + " removed.");
            } else {
                int count = archived.reservationsToCancel();
                Toasts.success(flightTable, flight.getFlightNumber() + " removed. "
                        + count + (count == 1 ? " reservation" : " reservations") + " refunded.");
            }
            onShow();
        } catch (BookingException | NotFoundException | AccessDeniedException e) {
            Toasts.error(flightTable, e.getMessage());
        }
    }

    private TableColumn<FlightSummary, FlightSummary> removeColumn() {
        TableColumn<FlightSummary, FlightSummary> column = new TableColumn<>("");
        column.setMinWidth(96);
        column.setSortable(false);
        column.setReorderable(false);
        column.getStyleClass().add("action-column");
        column.setCellValueFactory(cell -> new ReadOnlyObjectWrapper<>(cell.getValue()));
        column.setCellFactory(unused -> new TableCell<>() {
            private final Button button = new Button("Remove");

            {
                button.getStyleClass().addAll("small", "danger");
                button.setOnAction(event -> remove(getItem()));
            }

            @Override
            protected void updateItem(FlightSummary item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null || "Archived".equals(statusText(item.flight()))) {
                    setGraphic(null);
                } else {
                    setGraphic(button);
                }
            }
        });
        return column;
    }

    private TableColumn<FlightSummary, FlightSummary> editColumn() {
        TableColumn<FlightSummary, FlightSummary> column = new TableColumn<>("");
        column.setMinWidth(80);
        column.setSortable(false);
        column.setReorderable(false);
        column.getStyleClass().add("action-column");
        column.setCellValueFactory(cell -> new ReadOnlyObjectWrapper<>(cell.getValue()));
        column.setCellFactory(unused -> new TableCell<>() {
            private final Button button = new Button("Edit");

            {
                button.getStyleClass().add("small");
                button.setOnAction(event -> edit(getItem()));
            }

            @Override
            protected void updateItem(FlightSummary item, boolean empty) {
                super.updateItem(item, empty);
                // Cosmetic: only scheduled flights that haven't departed get an Edit button.
                setGraphic(empty || item == null || !"Scheduled".equals(statusText(item.flight())) ? null : button);
            }
        });
        return column;
    }
}
