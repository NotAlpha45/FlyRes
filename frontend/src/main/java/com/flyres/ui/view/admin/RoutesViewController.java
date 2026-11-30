package com.flyres.ui.view.admin;

import static com.flyres.control.FlightManagementController.DESTINATION;
import static com.flyres.control.FlightManagementController.ORIGIN;

import com.flyres.common.exception.AccessDeniedException;
import com.flyres.common.exception.ValidationException;
import com.flyres.domain.flight.Airport;
import com.flyres.domain.flight.Route;
import com.flyres.domain.flight.RouteOverview;
import com.flyres.ui.component.FormValidator;
import com.flyres.ui.component.Toasts;
import com.flyres.ui.navigation.ViewContext;
import java.util.List;
import java.util.stream.Collectors;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.fxml.FXML;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.util.StringConverter;

/**
 * &lt;&lt;boundary&gt;&gt; The administrator's Routes screen: the network from
 * {@code FlightManagementController.listRoutes}, and a form that calls {@code addRoute} once, optionally with the
 * return route. Errors appear inline under the airport pickers.
 */
public class RoutesViewController {

    @FXML
    private ComboBox<Airport> originBox;
    @FXML
    private Label originError;
    @FXML
    private ComboBox<Airport> destinationBox;
    @FXML
    private Label destinationError;
    @FXML
    private CheckBox returnBox;
    @FXML
    private Button addButton;
    @FXML
    private Label routesTitle;
    @FXML
    private TableView<RouteOverview> routeTable;
    @FXML
    private TableColumn<RouteOverview, String> originColumn;
    @FXML
    private TableColumn<RouteOverview, String> destinationColumn;
    @FXML
    private TableColumn<RouteOverview, String> upcomingColumn;

    private final ViewContext context;
    private FormValidator form;

    public RoutesViewController(ViewContext context) {
        this.context = context;
    }

    @FXML
    private void initialize() {
        form = new FormValidator()
                .field(ORIGIN, originBox, originError)
                .field(DESTINATION, destinationBox, destinationError);

        List<Airport> airports = context.backend().flightManagement().listAirports(context.session().requireUser());
        for (ComboBox<Airport> box : List.of(originBox, destinationBox)) {
            box.getItems().setAll(airports);
            box.setConverter(new AirportConverter());
            box.valueProperty().addListener((observable, oldValue, newValue) -> form.clearErrors());
        }

        originColumn.setCellValueFactory(cell -> text(describe(cell.getValue().route().origin())));
        destinationColumn.setCellValueFactory(cell -> text(describe(cell.getValue().route().destination())));
        upcomingColumn.setCellValueFactory(cell -> text(String.valueOf(cell.getValue().upcomingFlightCount())));
        Label empty = new Label("No routes yet.");
        empty.getStyleClass().add("empty-state");
        routeTable.setPlaceholder(empty);

        loadRoutes();
    }

    @FXML
    private void onSwap() {
        Airport origin = originBox.getValue();
        originBox.setValue(destinationBox.getValue());
        destinationBox.setValue(origin);
    }

    @FXML
    private void onAdd() {
        form.clearErrors();
        boolean includeReturn = returnBox.isSelected();
        List<Route> created;
        try {
            created = context.backend().flightManagement().addRoute(context.session().requireUser(),
                    code(originBox.getValue()), code(destinationBox.getValue()), includeReturn);
        } catch (ValidationException e) {
            e.getFieldErrors().forEach(form::showError);
            form.focusFirstError();
            return;
        } catch (AccessDeniedException e) {
            Toasts.error(addButton, e.getMessage());
            return;
        }
        Toasts.success(addButton, confirmation(created, includeReturn));
        originBox.setValue(null);
        destinationBox.setValue(null);
        loadRoutes();
        long firstId = created.get(0).id();
        routeTable.getItems().stream().filter(row -> row.route().id() == firstId).findFirst()
                .ifPresent(row -> {
                    routeTable.getSelectionModel().select(row);
                    routeTable.scrollTo(row);
                });
    }

    private void loadRoutes() {
        List<RouteOverview> routes = context.backend().flightManagement().listRoutes(context.session().requireUser());
        routeTable.getItems().setAll(routes);
        routesTitle.setText("Routes (" + routes.size() + ")");
    }

    /** "Added YYC → YHZ and YHZ → YYC." — or says the return route already existed. */
    private static String confirmation(List<Route> created, boolean includeReturn) {
        String added = created.stream().map(RoutesViewController::arrow).collect(Collectors.joining(" and "));
        String message = "Added " + added + ".";
        if (includeReturn && created.size() == 1) {
            message += " The return route already existed.";
        }
        return message;
    }

    private static String arrow(Route route) {
        return route.origin().code() + " → " + route.destination().code();
    }

    private static String describe(Airport airport) {
        return airport.code() + " · " + airport.city();
    }

    private static String code(Airport airport) {
        return airport == null ? null : airport.code();
    }

    private static ReadOnlyStringWrapper text(String value) {
        return new ReadOnlyStringWrapper(value);
    }

    private static final class AirportConverter extends StringConverter<Airport> {
        @Override
        public String toString(Airport airport) {
            return airport == null ? "" : describe(airport);
        }

        @Override
        public Airport fromString(String text) {
            throw new UnsupportedOperationException("The airport picker is not editable");
        }
    }
}
