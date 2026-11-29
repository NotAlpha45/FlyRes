package com.flyres.ui.view.schedule;

import static com.flyres.control.FlightSearchController.AIRLINE;
import static com.flyres.control.FlightSearchController.FROM;
import static com.flyres.control.FlightSearchController.ORIGIN;
import static com.flyres.control.FlightSearchController.TO;

import com.flyres.common.exception.NotFoundException;
import com.flyres.common.exception.ValidationException;
import com.flyres.control.FlightSearchController;
import com.flyres.domain.booking.PassengerEntry;
import com.flyres.domain.flight.Airline;
import com.flyres.domain.flight.Airport;
import com.flyres.domain.flight.Flight;
import com.flyres.domain.flight.FlightSummary;
import com.flyres.domain.flight.ScheduleQuery;
import com.flyres.domain.user.User;
import com.flyres.ui.component.FlightTable;
import com.flyres.ui.component.FormValidator;
import com.flyres.ui.component.Formats;
import com.flyres.ui.component.Toasts;
import com.flyres.ui.navigation.ViewContext;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.fxml.FXML;
import javafx.scene.control.ComboBox;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Label;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.layout.VBox;
import javafx.util.StringConverter;

/**
 * &lt;&lt;boundary&gt;&gt; The flight schedule for agents and administrators. Show calls
 * {@code FlightSearchController.getSchedule} once and lists the flights with their load; selecting a flight
 * calls {@code BookingController.listPassengers} once and shows its passenger list below.
 */
public class ScheduleViewController {

    /** The default range: today and the next seven days. */
    private static final int DEFAULT_DAYS = 7;

    /** The "All" choices; a blank code means "no filter" to the control. */
    private static final Airline ALL_AIRLINES = new Airline(0, "", "All airlines");
    private static final Airport ALL_ORIGINS = new Airport(0, "", "All origins", "", "");

    @FXML
    private DatePicker fromPicker;
    @FXML
    private Label fromError;
    @FXML
    private DatePicker toPicker;
    @FXML
    private Label toError;
    @FXML
    private ComboBox<Airline> airlineBox;
    @FXML
    private Label airlineError;
    @FXML
    private ComboBox<Airport> originBox;
    @FXML
    private Label originError;
    @FXML
    private Label resultsTitle;
    @FXML
    private FlightTable scheduleTable;
    @FXML
    private VBox passengerCard;
    @FXML
    private Label passengerTitle;
    @FXML
    private Label passengerSummary;
    @FXML
    private TableView<PassengerEntry> passengerTable;
    @FXML
    private TableColumn<PassengerEntry, String> seatColumn;
    @FXML
    private TableColumn<PassengerEntry, String> nameColumn;
    @FXML
    private TableColumn<PassengerEntry, String> emailColumn;
    @FXML
    private TableColumn<PassengerEntry, String> codeColumn;

    private final ViewContext context;
    private FormValidator form;

    public ScheduleViewController(ViewContext context) {
        this.context = context;
    }

    @FXML
    private void initialize() {
        form = new FormValidator()
                .field(FROM, fromPicker, fromError)
                .field(TO, toPicker, toError)
                .field(AIRLINE, airlineBox, airlineError)
                .field(ORIGIN, originBox, originError);

        User user = context.session().requireUser();
        FlightSearchController search = context.backend().flightSearch();

        List<Airline> airlines = new ArrayList<>();
        airlines.add(ALL_AIRLINES);
        airlines.addAll(search.listAirlines(user));
        airlineBox.getItems().setAll(airlines);
        airlineBox.setConverter(converter(Airline::name));
        airlineBox.setValue(ALL_AIRLINES);

        List<Airport> origins = new ArrayList<>();
        origins.add(ALL_ORIGINS);
        origins.addAll(search.listAirports(user));
        originBox.getItems().setAll(origins);
        originBox.setConverter(converter(airport -> airport.code().isEmpty()
                ? airport.name() : airport.code() + " · " + airport.city()));
        originBox.setValue(ALL_ORIGINS);

        LocalDate today = LocalDate.now();
        fromPicker.setValue(today);
        toPicker.setValue(today.plusDays(DEFAULT_DAYS));
        fromPicker.valueProperty().addListener((observable, oldValue, newValue) -> form.clearErrors());
        toPicker.valueProperty().addListener((observable, oldValue, newValue) -> form.clearErrors());

        scheduleTable.addLoadColumn();
        scheduleTable.getSelectionModel().selectedItemProperty()
                .addListener((observable, oldValue, selected) -> showPassengers(selected));

        seatColumn.setCellValueFactory(cell -> text(cell.getValue().seatLabel()));
        nameColumn.setCellValueFactory(cell -> text(cell.getValue().customerName()));
        emailColumn.setCellValueFactory(cell -> text(cell.getValue().email()));
        codeColumn.setCellValueFactory(cell -> text(cell.getValue().confirmationCode()));
        Label noPassengers = new Label("No passengers yet.");
        noPassengers.getStyleClass().add("empty-state");
        passengerTable.setPlaceholder(noPassengers);

        onShow();
    }

    @FXML
    private void onShow() {
        form.clearErrors();
        ScheduleQuery query = new ScheduleQuery(fromPicker.getValue(), toPicker.getValue(),
                code(airlineBox.getValue() == null ? null : airlineBox.getValue().code()),
                code(originBox.getValue() == null ? null : originBox.getValue().code()));
        List<FlightSummary> flights;
        try {
            flights = context.backend().flightSearch().getSchedule(context.session().requireUser(), query);
        } catch (ValidationException e) {
            e.getFieldErrors().forEach(form::showError);
            form.focusFirstError();
            return;
        }
        hidePassengers();
        scheduleTable.getItems().setAll(flights);
        String range = Formats.date(query.from()) + " – " + Formats.date(query.to());
        resultsTitle.setText(flights.isEmpty() ? "Flights · " + range
                : flights.size() + (flights.size() == 1 ? " flight" : " flights") + " · " + range);
        scheduleTable.setEmptyMessage("No scheduled flights match these dates and filters.");
    }

    private void showPassengers(FlightSummary selected) {
        if (selected == null) {
            hidePassengers();
            return;
        }
        Flight flight = selected.flight();
        List<PassengerEntry> passengers;
        try {
            passengers = context.backend().booking().listPassengers(context.session().requireUser(), flight.getId());
        } catch (NotFoundException e) {
            Toasts.error(scheduleTable, e.getMessage());
            hidePassengers();
            return;
        }
        passengerTitle.setText("Passengers · " + flight.getFlightNumber() + " "
                + flight.getRoute().origin().code() + " → " + flight.getRoute().destination().code());
        passengerSummary.setText(Formats.dateTime(flight.getDepartureTime()) + " · Load "
                + FlightTable.load(selected) + " · " + passengers.size()
                + (passengers.size() == 1 ? " passenger" : " passengers"));
        passengerTable.getItems().setAll(passengers);
        passengerCard.setVisible(true);
        passengerCard.setManaged(true);
    }

    private void hidePassengers() {
        passengerTable.getItems().clear();
        passengerCard.setVisible(false);
        passengerCard.setManaged(false);
    }

    /** A blank code (an "All" choice) becomes null, meaning no filter. */
    private static String code(String code) {
        return code == null || code.isBlank() ? null : code;
    }

    private static ReadOnlyStringWrapper text(String value) {
        return new ReadOnlyStringWrapper(value);
    }

    private static <T> StringConverter<T> converter(Function<T, String> toText) {
        return new StringConverter<>() {
            @Override
            public String toString(T value) {
                return value == null ? "" : toText.apply(value);
            }

            @Override
            public T fromString(String text) {
                throw new UnsupportedOperationException("The filter is not editable");
            }
        };
    }
}
