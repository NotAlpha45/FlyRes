package com.flyres.ui.view.home;

import com.flyres.common.exception.AccessDeniedException;
import com.flyres.domain.booking.MyTrips;
import com.flyres.domain.booking.Reservation;
import com.flyres.domain.flight.Flight;
import com.flyres.domain.flight.FlightStatusFilter;
import com.flyres.domain.flight.ScheduleQuery;
import com.flyres.domain.promotion.PromotionOverview;
import com.flyres.domain.promotion.PromotionStatus;
import com.flyres.domain.user.Role;
import com.flyres.domain.user.User;
import com.flyres.ui.component.FlightTable;
import com.flyres.ui.component.Formats;
import com.flyres.ui.component.Toasts;
import com.flyres.ui.navigation.ViewContext;
import com.flyres.ui.navigation.ViewId;
import com.flyres.ui.view.admin.FlightFormViewController;
import com.flyres.ui.view.admin.PromotionsViewController;
import com.flyres.ui.view.customers.CustomerListViewController;
import com.flyres.ui.view.trips.TripDetailsViewController;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.List;
import javafx.fxml.FXML;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.VBox;

/**
 * &lt;&lt;boundary&gt;&gt; The Home dashboard. It shows the section for the signed-in role and fills it from existing
 * control reads only; it counts and formats what they return, nothing more. The screen is rebuilt every time Home is
 * opened, so the cards never show stale numbers.
 */
public class HomeViewController {
    /** How far ahead the admin's "scheduled flights" count looks; matches the Flights screen's default range. */
    private static final int ADMIN_DAYS_AHEAD = 30;
    private static final DateTimeFormatter MONTH = DateTimeFormatter.ofPattern("MMMM");

    @FXML private Label greeting;

    @FXML private VBox customerHome;
    @FXML private VBox nextTripBox;
    @FXML private VBox noTripBox;
    @FXML private Label nextTripRoute;
    @FXML private Label nextTripDeparture;
    @FXML private Label nextTripSeat;
    @FXML private Label nextTripCode;
    @FXML private Label upcomingCount;
    @FXML private Label offersCount;

    @FXML private VBox agentHome;
    @FXML private TextField customerQuery;
    @FXML private FlightTable departingToday;

    @FXML private VBox adminHome;
    @FXML private Label todayCount;
    @FXML private Label upcomingFlightsLabel;
    @FXML private Label upcomingFlightsCount;
    @FXML private Label promotionsThisMonthLabel;
    @FXML private Label promotionsThisMonth;
    @FXML private Label promotionsNextMonthLabel;
    @FXML private Label promotionsNextMonth;

    private final ViewContext context;
    private Reservation nextTrip;

    public HomeViewController(ViewContext context) {
        this.context = context;
    }

    @FXML
    private void initialize() {
        User user = context.session().requireUser();
        greeting.setText("Welcome, " + user.getFirstName());
        try {
            if (user.hasRole(Role.CUSTOMER)) {
                showCustomer(user);
            } else if (user.hasRole(Role.AGENT)) {
                showAgent(user);
            } else if (user.hasRole(Role.ADMIN)) {
                showAdmin(user);
            }
        } catch (AccessDeniedException e) {
            Toasts.error(greeting, e.getMessage());
        }
    }

    // ---------- Customer ----------

    private void showCustomer(User user) {
        show(customerHome);
        MyTrips trips = context.backend().booking().listMyReservations(user);
        // MyTrips lists upcoming trips soonest first.
        nextTrip = trips.upcoming().isEmpty() ? null : trips.upcoming().get(0).reservation();
        nextTripBox.setVisible(nextTrip != null);
        nextTripBox.setManaged(nextTrip != null);
        noTripBox.setVisible(nextTrip == null);
        noTripBox.setManaged(nextTrip == null);
        if (nextTrip != null) {
            Flight flight = nextTrip.getFlight();
            nextTripRoute.setText(flight.getFlightNumber() + " · " + flight.getRoute().origin().code() + " → "
                    + flight.getRoute().destination().code());
            nextTripDeparture.setText(Formats.dateTime(flight.getDepartureTime()));
            nextTripSeat.setText(nextTrip.getSeat().label());
            nextTripCode.setText(nextTrip.getConfirmationCode());
        }
        upcomingCount.setText(Integer.toString(trips.upcoming().size()));
        offersCount.setText(Integer.toString(context.backend().promotions().listMyPromotions(user).size()));
    }

    @FXML
    private void onViewNextTrip() {
        TripDetailsViewController details = context.router().goTo(ViewId.TRIP_DETAILS);
        details.showTrip(nextTrip.getId());
    }

    @FXML
    private void onSearchFlights() {
        context.router().goTo(ViewId.FLIGHT_SEARCH);
    }

    @FXML
    private void onMyTrips() {
        context.router().goTo(ViewId.MY_TRIPS);
    }

    @FXML
    private void onOffers() {
        context.router().goTo(ViewId.OFFERS);
    }

    // ---------- Flight agent ----------

    private void showAgent(User user) {
        show(agentHome);
        LocalDate today = LocalDate.now();
        departingToday.addLoadColumn();
        departingToday.setEmptyMessage("No more flights depart today.");
        // getSchedule never returns flights that have already departed.
        departingToday.getItems().setAll(context.backend().flightSearch()
                .getSchedule(user, new ScheduleQuery(today, today, null, null)));
    }

    @FXML
    private void onFindCustomer() {
        String query = customerQuery.getText() == null ? "" : customerQuery.getText().strip();
        CustomerListViewController customers = context.router().goTo(ViewId.CUSTOMERS);
        customers.restoreSearch(query);
    }

    @FXML
    private void onSchedule() {
        context.router().goTo(ViewId.SCHEDULE);
    }

    // ---------- Administrator ----------

    private void showAdmin(User user) {
        show(adminHome);
        LocalDate today = LocalDate.now();
        var flights = context.backend().flightManagement();
        todayCount.setText(Integer.toString(
                flights.listFlights(user, today, today, FlightStatusFilter.SCHEDULED).size()));
        upcomingFlightsLabel.setText("Scheduled flights, next " + ADMIN_DAYS_AHEAD + " days");
        upcomingFlightsCount.setText(Integer.toString(flights.listFlights(user, today,
                today.plusDays(ADMIN_DAYS_AHEAD), FlightStatusFilter.SCHEDULED).size()));

        YearMonth thisMonth = YearMonth.now();
        promotionsThisMonthLabel.setText("Promotions in " + MONTH.format(thisMonth));
        promotionsThisMonth.setText(Integer.toString(scheduledPromotions(user, thisMonth)));
        promotionsNextMonthLabel.setText("Promotions in " + MONTH.format(thisMonth.plusMonths(1)));
        promotionsNextMonth.setText(Integer.toString(scheduledPromotions(user, thisMonth.plusMonths(1))));
    }

    /** How many of {@code month}'s promotions are still scheduled (archived ones are not counted). */
    private int scheduledPromotions(User user, YearMonth month) {
        List<PromotionOverview> promotions = context.backend().promotions().listPromotions(user, month);
        return (int) promotions.stream()
                .filter(overview -> overview.promotion().getStatus() == PromotionStatus.SCHEDULED)
                .count();
    }

    @FXML
    private void onManageFlights() {
        context.router().goTo(ViewId.MANAGE_FLIGHTS);
    }

    @FXML
    private void onNewFlight() {
        LocalDate today = LocalDate.now();
        FlightFormViewController form = context.router().goTo(ViewId.FLIGHT_FORM);
        form.newFlight(today, today.plusDays(ADMIN_DAYS_AHEAD), FlightStatusFilter.ALL);
    }

    @FXML
    private void onPromotions() {
        context.router().goTo(ViewId.PROMOTIONS);
    }

    @FXML
    private void onNewPromotion() {
        PromotionsViewController promotions = context.router().goTo(ViewId.PROMOTIONS);
        promotions.startNewPromotion();
    }

    private static void show(VBox section) {
        section.setVisible(true);
        section.setManaged(true);
    }
}
