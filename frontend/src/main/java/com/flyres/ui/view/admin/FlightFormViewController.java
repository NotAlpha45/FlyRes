package com.flyres.ui.view.admin;

import static com.flyres.control.FlightManagementController.AIRCRAFT_ID;
import static com.flyres.control.FlightManagementController.ARRIVAL;
import static com.flyres.control.FlightManagementController.DEPARTURE;
import static com.flyres.control.FlightManagementController.FLIGHT_NUMBER;
import static com.flyres.control.FlightManagementController.PRICE;
import static com.flyres.control.FlightManagementController.ROUTE_ID;

import com.flyres.common.exception.AccessDeniedException;
import com.flyres.common.exception.BookingException;
import com.flyres.common.exception.NotFoundException;
import com.flyres.common.exception.ValidationException;
import com.flyres.domain.flight.Aircraft;
import com.flyres.domain.flight.AircraftOverview;
import com.flyres.domain.flight.Flight;
import com.flyres.domain.flight.FlightRequest;
import com.flyres.domain.flight.FlightStatusFilter;
import com.flyres.domain.flight.FlightSummary;
import com.flyres.domain.flight.FlightUpdate;
import com.flyres.domain.flight.Route;
import com.flyres.domain.flight.RouteOverview;
import com.flyres.domain.user.User;
import com.flyres.ui.component.FormValidator;
import com.flyres.ui.component.Formats;
import com.flyres.ui.component.Toasts;
import com.flyres.ui.navigation.ViewContext;
import com.flyres.ui.navigation.ViewId;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Function;
import java.util.regex.Pattern;
import javafx.application.Platform;
import javafx.fxml.FXML;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.util.StringConverter;

/**
 * &lt;&lt;boundary&gt;&gt; The administrator's flight form, in one of two modes:
 * <ul>
 *   <li><b>new</b> ({@link #newFlight}): Save calls {@code FlightManagementController.createFlight} once;</li>
 *   <li><b>edit</b> ({@link #editFlight}): number, route and aircraft are read-only; Save calls
 *   {@code updateFlight} once.</li>
 * </ul>
 * The view only turns text into values (a dollar amount into cents, "14:00" into a time) and reports text it
 * can't read under its field; every business rule is checked by the control.
 */
public class FlightFormViewController {

    /** {@code 189}, {@code 189.5}, {@code $189.00}, {@code 1,299.99}: whole dollars and at most 2 decimals. */
    private static final Pattern DOLLARS = Pattern.compile("^\\d{1,3}(,?\\d{3})*(\\.\\d{1,2})?$");
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("H:mm");

    @FXML
    private Label formTitle;
    @FXML
    private Label bookedNote;
    @FXML
    private TextField numberField;
    @FXML
    private Label numberError;
    @FXML
    private ComboBox<Route> routeBox;
    @FXML
    private Label routeError;
    @FXML
    private ComboBox<Aircraft> aircraftBox;
    @FXML
    private Label aircraftError;
    @FXML
    private DatePicker departureDate;
    @FXML
    private TextField departureTime;
    @FXML
    private Label departureError;
    @FXML
    private DatePicker arrivalDate;
    @FXML
    private TextField arrivalTime;
    @FXML
    private Label arrivalError;
    @FXML
    private TextField priceField;
    @FXML
    private Label priceError;
    @FXML
    private Button saveButton;

    private final ViewContext context;
    private FormValidator form;
    /** The flight being edited, or null for a new flight. */
    private Flight editing;
    /** The Flights filters to restore on the way back. */
    private LocalDate returnFrom;
    private LocalDate returnTo;
    private FlightStatusFilter returnStatus = FlightStatusFilter.ALL;

    public FlightFormViewController(ViewContext context) {
        this.context = context;
    }

    @FXML
    private void initialize() {
        form = new FormValidator()
                .field(FLIGHT_NUMBER, numberField, numberError)
                .field(ROUTE_ID, routeBox, routeError)
                .field(AIRCRAFT_ID, aircraftBox, aircraftError)
                .field(DEPARTURE, departureTime, departureError)
                .field(ARRIVAL, arrivalTime, arrivalError)
                .field(PRICE, priceField, priceError);

        User admin = context.session().requireUser();
        routeBox.getItems().setAll(context.backend().flightManagement().listRoutes(admin).stream()
                .map(RouteOverview::route).toList());
        routeBox.setConverter(converter(route -> route.origin().code() + " → " + route.destination().code()
                + "  (" + route.origin().city() + " to " + route.destination().city() + ")"));
        aircraftBox.getItems().setAll(context.backend().flightManagement().listAircraft(admin).stream()
                .map(AircraftOverview::aircraft).toList());
        aircraftBox.setConverter(converter(aircraft -> aircraft.registration() + " · " + aircraft.model() + " · "
                + aircraft.airline().name() + " · " + aircraft.capacity() + " seats"));
        for (DatePicker picker : new DatePicker[] {departureDate, arrivalDate}) {
            picker.valueProperty().addListener((observable, oldValue, newValue) -> form.clearErrors());
        }
        // Arrival is usually the same day: follow the departure date until the admin picks one.
        departureDate.valueProperty().addListener((observable, oldValue, newValue) -> {
            if (arrivalDate.getValue() == null || arrivalDate.getValue().equals(oldValue)) {
                arrivalDate.setValue(newValue);
            }
        });
    }

    /** Opens the form for a new flight; Back returns to Flights with these filters. */
    public void newFlight(LocalDate from, LocalDate to, FlightStatusFilter status) {
        rememberFilters(from, to, status);
        Platform.runLater(numberField::requestFocus);
    }

    /** Opens the form for {@code summary}'s flight, prefilled; only its times and price can change. */
    public void editFlight(FlightSummary summary, LocalDate from, LocalDate to, FlightStatusFilter status) {
        rememberFilters(from, to, status);
        Flight flight = summary.flight();
        editing = flight;
        formTitle.setText("Edit " + flight.getFlightNumber() + " · " + Formats.date(flight.getDepartureTime()
                .toLocalDate()));
        saveButton.setText("Save changes");
        numberField.setText(flight.getFlightNumber());
        routeBox.setValue(routeBox.getItems().stream().filter(route -> route.id() == flight.getRoute().id())
                .findFirst().orElse(flight.getRoute()));
        aircraftBox.setValue(aircraftBox.getItems().stream()
                .filter(aircraft -> aircraft.id() == flight.getAircraft().id()).findFirst()
                .orElse(flight.getAircraft()));
        numberField.setDisable(true);
        routeBox.setDisable(true);
        aircraftBox.setDisable(true);
        departureDate.setValue(flight.getDepartureTime().toLocalDate());
        departureTime.setText(TIME.format(flight.getDepartureTime()));
        arrivalDate.setValue(flight.getArrivalTime().toLocalDate());
        arrivalTime.setText(TIME.format(flight.getArrivalTime()));
        priceField.setText(new BigDecimal(flight.getPriceCents()).movePointLeft(2).toPlainString());
        int booked = summary.bookedSeats();
        if (booked > 0) {
            bookedNote.setText(booked + (booked == 1 ? " passenger is" : " passengers are")
                    + " booked on this flight. They keep the price they paid; tell them about schedule changes.");
            bookedNote.setVisible(true);
            bookedNote.setManaged(true);
        }
        Platform.runLater(departureTime::requestFocus);
    }

    @FXML
    private void onSave() {
        form.clearErrors();
        Map<String, String> unreadable = new LinkedHashMap<>();
        LocalDateTime departure = dateTime(departureDate, departureTime, DEPARTURE, unreadable);
        LocalDateTime arrival = dateTime(arrivalDate, arrivalTime, ARRIVAL, unreadable);
        long priceCents = cents(priceField.getText(), unreadable);
        if (!unreadable.isEmpty()) {
            unreadable.forEach(form::showError);
            form.focusFirstError();
            return;
        }

        User admin = context.session().requireUser();
        Flight saved;
        try {
            if (editing == null) {
                Route route = routeBox.getValue();
                Aircraft aircraft = aircraftBox.getValue();
                saved = context.backend().flightManagement().createFlight(admin, new FlightRequest(
                        numberField.getText(), route == null ? 0 : route.id(), aircraft == null ? 0 : aircraft.id(),
                        departure, arrival, priceCents));
            } else {
                saved = context.backend().flightManagement().updateFlight(admin, editing.getId(),
                        new FlightUpdate(departure, arrival, priceCents));
            }
        } catch (ValidationException e) {
            e.getFieldErrors().forEach(form::showError);
            form.focusFirstError();
            return;
        } catch (BookingException | NotFoundException | AccessDeniedException e) {
            // E.g. the flight departed or was archived while the form was open.
            Toasts.error(saveButton, e.getMessage());
            backToFlights();
            return;
        }
        Toasts.success(saveButton, (editing == null ? "Created " : "Saved ") + saved.getFlightNumber() + " on "
                + Formats.dateTime(saved.getDepartureTime()) + ".");
        backToFlights();
    }

    @FXML
    private void onCancel() {
        backToFlights();
    }

    private void backToFlights() {
        ManageFlightsViewController flights = context.router().goTo(ViewId.MANAGE_FLIGHTS);
        if (returnFrom != null && returnTo != null) {
            flights.restore(returnFrom, returnTo, returnStatus);
        }
    }

    private void rememberFilters(LocalDate from, LocalDate to, FlightStatusFilter status) {
        returnFrom = from;
        returnTo = to;
        returnStatus = status == null ? FlightStatusFilter.ALL : status;
    }

    /**
     * The date and the "HH:mm" time together, or null if either is missing (the control then asks for it).
     * Time text that isn't a time is reported under {@code field}.
     */
    private static LocalDateTime dateTime(DatePicker date, TextField time, String field,
                                          Map<String, String> unreadable) {
        String text = time.getText() == null ? "" : time.getText().strip();
        if (text.isEmpty()) {
            return null;
        }
        LocalTime parsed;
        try {
            parsed = LocalTime.parse(text, TIME);
        } catch (DateTimeParseException e) {
            unreadable.put(field, "Use 24-hour time, like 14:00.");
            return null;
        }
        return date.getValue() == null ? null : date.getValue().atTime(parsed);
    }

    /** A dollar amount in cents; text that isn't an amount is reported under the price field. */
    private static long cents(String text, Map<String, String> unreadable) {
        String amount = text == null ? "" : text.strip();
        if (amount.startsWith("$")) {
            amount = amount.substring(1).strip();
        }
        if (amount.isEmpty()) {
            return 0;
        }
        if (!DOLLARS.matcher(amount).matches()) {
            unreadable.put(PRICE, "Enter a price in dollars, like 199 or 199.50.");
            return 0;
        }
        return new BigDecimal(amount.replace(",", "")).movePointRight(2).longValueExact();
    }

    private static <T> StringConverter<T> converter(Function<T, String> toText) {
        return new StringConverter<>() {
            @Override
            public String toString(T value) {
                return value == null ? "" : toText.apply(value);
            }

            @Override
            public T fromString(String text) {
                throw new UnsupportedOperationException("The picker is not editable");
            }
        };
    }
}
