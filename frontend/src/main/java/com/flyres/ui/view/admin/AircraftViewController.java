package com.flyres.ui.view.admin;

import static com.flyres.control.FlightManagementController.AIRLINE_ID;
import static com.flyres.control.FlightManagementController.MODEL;
import static com.flyres.control.FlightManagementController.REGISTRATION;
import static com.flyres.control.FlightManagementController.SEATS_PER_ROW;
import static com.flyres.control.FlightManagementController.SEAT_ROWS;

import com.flyres.common.exception.AccessDeniedException;
import com.flyres.common.exception.NotFoundException;
import com.flyres.common.exception.ValidationException;
import com.flyres.domain.flight.Aircraft;
import com.flyres.domain.flight.AircraftOverview;
import com.flyres.domain.flight.AircraftRequest;
import com.flyres.domain.flight.Airline;
import com.flyres.ui.component.FormValidator;
import com.flyres.ui.component.Toasts;
import com.flyres.ui.navigation.ViewContext;
import java.util.List;
import java.util.function.Function;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.fxml.FXML;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.Spinner;
import javafx.scene.control.SpinnerValueFactory;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.layout.VBox;
import javafx.util.StringConverter;

/**
 * &lt;&lt;boundary&gt;&gt; The administrator's Aircraft screen: the fleet from
 * {@code FlightManagementController.listAircraft}, and a form card that calls {@code addAircraft} or
 * {@code updateAircraft} once. Errors appear inline under their fields.
 */
public class AircraftViewController {

    /**
     * The spinners accept more than the allowed range so an out-of-range number reaches the control, which
     * explains the limit inline instead of the spinner silently clamping it.
     */
    private static final int SPINNER_MAX = 99;

    @FXML
    private Label fleetTitle;
    @FXML
    private Button addButton;
    @FXML
    private TableView<AircraftOverview> aircraftTable;
    @FXML
    private TableColumn<AircraftOverview, String> registrationColumn;
    @FXML
    private TableColumn<AircraftOverview, String> modelColumn;
    @FXML
    private TableColumn<AircraftOverview, String> airlineColumn;
    @FXML
    private TableColumn<AircraftOverview, String> layoutColumn;
    @FXML
    private TableColumn<AircraftOverview, String> capacityColumn;
    @FXML
    private TableColumn<AircraftOverview, String> upcomingColumn;
    @FXML
    private TableColumn<AircraftOverview, AircraftOverview> actionColumn;
    @FXML
    private VBox formCard;
    @FXML
    private Label formTitle;
    @FXML
    private Label layoutNote;
    @FXML
    private ComboBox<Airline> airlineBox;
    @FXML
    private Label airlineError;
    @FXML
    private TextField registrationField;
    @FXML
    private Label registrationError;
    @FXML
    private TextField modelField;
    @FXML
    private Label modelError;
    @FXML
    private Spinner<Integer> rowsSpinner;
    @FXML
    private Label rowsError;
    @FXML
    private Spinner<Integer> seatsSpinner;
    @FXML
    private Label seatsError;
    @FXML
    private Label capacityLabel;
    @FXML
    private Button saveButton;

    private final ViewContext context;
    private FormValidator form;
    /** The aircraft being edited, or null when adding. */
    private Aircraft editing;

    public AircraftViewController(ViewContext context) {
        this.context = context;
    }

    @FXML
    private void initialize() {
        form = new FormValidator()
                .field(AIRLINE_ID, airlineBox, airlineError)
                .field(REGISTRATION, registrationField, registrationError)
                .field(MODEL, modelField, modelError)
                .field(SEAT_ROWS, rowsSpinner, rowsError)
                .field(SEATS_PER_ROW, seatsSpinner, seatsError);

        registrationColumn.setCellValueFactory(cell -> text(cell.getValue().aircraft().registration()));
        modelColumn.setCellValueFactory(cell -> text(cell.getValue().aircraft().model()));
        airlineColumn.setCellValueFactory(cell -> text(cell.getValue().aircraft().airline().name()));
        layoutColumn.setCellValueFactory(cell -> text(layout(cell.getValue().aircraft())));
        capacityColumn.setCellValueFactory(cell -> text(String.valueOf(cell.getValue().aircraft().capacity())));
        upcomingColumn.setCellValueFactory(cell -> text(String.valueOf(cell.getValue().upcomingFlightCount())));
        actionColumn.setCellValueFactory(cell -> new ReadOnlyObjectWrapper<>(cell.getValue()));
        actionColumn.setCellFactory(unused -> new EditButtonCell());
        Label empty = new Label("No aircraft yet.");
        empty.getStyleClass().add("empty-state");
        aircraftTable.setPlaceholder(empty);

        airlineBox.setConverter(converter(Airline::name));
        airlineBox.getItems().setAll(context.backend().flightManagement().listAirlines(context.session().requireUser()));
        rowsSpinner.setValueFactory(new SpinnerValueFactory.IntegerSpinnerValueFactory(0, SPINNER_MAX, 20));
        seatsSpinner.setValueFactory(new SpinnerValueFactory.IntegerSpinnerValueFactory(0, SPINNER_MAX, 6));
        rowsSpinner.getEditor().textProperty().addListener((observable, oldText, newText) -> showCapacity());
        seatsSpinner.getEditor().textProperty().addListener((observable, oldText, newText) -> showCapacity());
        airlineBox.valueProperty().addListener((observable, oldValue, newValue) -> form.clearErrors());

        loadFleet();
    }

    @FXML
    private void onAdd() {
        editing = null;
        formTitle.setText("Add aircraft");
        saveButton.setText("Add aircraft");
        setLayoutNote(false);
        airlineBox.setValue(null);
        registrationField.setText("");
        modelField.setText("");
        rowsSpinner.getValueFactory().setValue(20);
        seatsSpinner.getValueFactory().setValue(6);
        openForm();
    }

    private void edit(AircraftOverview row) {
        Aircraft aircraft = row.aircraft();
        editing = aircraft;
        formTitle.setText("Edit " + aircraft.registration());
        saveButton.setText("Save changes");
        setLayoutNote(row.upcomingFlightCount() > 0);
        airlineBox.setValue(airlineBox.getItems().stream()
                .filter(airline -> airline.id() == aircraft.airline().id()).findFirst().orElse(null));
        registrationField.setText(aircraft.registration());
        modelField.setText(aircraft.model());
        rowsSpinner.getValueFactory().setValue(aircraft.seatRows());
        seatsSpinner.getValueFactory().setValue(aircraft.seatsPerRow());
        openForm();
    }

    @FXML
    private void onSave() {
        form.clearErrors();
        Airline airline = airlineBox.getValue();
        AircraftRequest request = new AircraftRequest(airline == null ? 0 : airline.id(),
                registrationField.getText(), modelField.getText(), number(rowsSpinner), number(seatsSpinner));
        Aircraft saved;
        try {
            saved = editing == null
                    ? context.backend().flightManagement().addAircraft(context.session().requireUser(), request)
                    : context.backend().flightManagement().updateAircraft(context.session().requireUser(),
                            editing.id(), request);
        } catch (ValidationException e) {
            e.getFieldErrors().forEach(form::showError);
            form.focusFirstError();
            return;
        } catch (NotFoundException | AccessDeniedException e) {
            Toasts.error(saveButton, e.getMessage());
            return;
        }
        Toasts.success(addButton, (editing == null ? "Added " : "Saved ") + saved.registration() + ".");
        closeForm();
        loadFleet();
        aircraftTable.getItems().stream().filter(row -> row.aircraft().id() == saved.id()).findFirst()
                .ifPresent(row -> aircraftTable.getSelectionModel().select(row));
    }

    @FXML
    private void onCancel() {
        closeForm();
    }

    private void loadFleet() {
        List<AircraftOverview> fleet = context.backend().flightManagement()
                .listAircraft(context.session().requireUser());
        aircraftTable.getItems().setAll(fleet);
        fleetTitle.setText("Fleet (" + fleet.size() + ")");
    }

    private void openForm() {
        form.clearErrors();
        formCard.setVisible(true);
        formCard.setManaged(true);
        showCapacity();
        Platform.runLater(() -> (editing == null ? airlineBox : modelField).requestFocus());
    }

    private void closeForm() {
        form.clearErrors();
        formCard.setVisible(false);
        formCard.setManaged(false);
        editing = null;
    }

    private void setLayoutNote(boolean visible) {
        layoutNote.setVisible(visible);
        layoutNote.setManaged(visible);
    }

    /** Display only: the control decides whether the layout is allowed. */
    private void showCapacity() {
        int rows = number(rowsSpinner);
        int seats = number(seatsSpinner);
        capacityLabel.setText(rows > 0 && seats > 0 ? (rows * seats) + " seats" : "—");
    }

    /** What the spinner's text says, or 0 if it isn't a whole number (the control then reports the field). */
    private static int number(Spinner<Integer> spinner) {
        try {
            return Integer.parseInt(spinner.getEditor().getText().strip());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static String layout(Aircraft aircraft) {
        return aircraft.seatRows() + " × " + aircraft.seatsPerRow();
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
                throw new UnsupportedOperationException("The picker is not editable");
            }
        };
    }

    /** An Edit button in each row. */
    private final class EditButtonCell extends TableCell<AircraftOverview, AircraftOverview> {
        private final Button button = new Button("Edit");

        private EditButtonCell() {
            button.getStyleClass().add("small");
            button.setOnAction(event -> edit(getItem()));
        }

        @Override
        protected void updateItem(AircraftOverview item, boolean empty) {
            super.updateItem(item, empty);
            setGraphic(empty || item == null ? null : button);
        }
    }
}
