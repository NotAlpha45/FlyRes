package com.flyres.ui.navigation;

import com.flyres.domain.user.Role;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/**
 * Every screen of the application: its title, its FXML file, whether it is shown inside the
 * app shell (sidebar and top bar) or fills the whole window, and which roles see it in the sidebar.
 * Hiding a sidebar entry is cosmetic; the controls enforce roles.
 */
public enum ViewId {

    LOGIN("Log in", "auth/LoginView.fxml", false),
    REGISTER("Create account", "auth/RegisterView.fxml", false),
    HOME("Home", "home/HomeView.fxml", true, Role.CUSTOMER, Role.AGENT, Role.ADMIN),
    FLIGHT_SEARCH("Search flights", "search/FlightSearchView.fxml", true, Role.CUSTOMER, Role.AGENT),
    MY_TRIPS("My trips", "trips/MyTripsView.fxml", true, Role.CUSTOMER),
    OFFERS("Offers", "offers/OffersView.fxml", true, Role.CUSTOMER),
    /** Opened from My trips; not listed in the sidebar. */
    TRIP_DETAILS("Trip details", "trips/TripDetailsView.fxml", true),
    /** Opened from Trip details; not listed in the sidebar. */
    CHANGE_SEAT("Change seat", "trips/ChangeSeatView.fxml", true),
    CUSTOMERS("Customers", "customers/CustomerListView.fxml", true, Role.AGENT),
    SCHEDULE("Flight schedule", "schedule/ScheduleView.fxml", true, Role.AGENT, Role.ADMIN),
    MANAGE_FLIGHTS("Flights", "admin/ManageFlightsView.fxml", true, Role.ADMIN),
    /** Opened from Flights (New flight); not listed in the sidebar. */
    FLIGHT_FORM("New flight", "admin/FlightFormView.fxml", true),
    /** The same form in edit mode, opened from Flights; not listed in the sidebar. */
    FLIGHT_EDIT("Edit flight", "admin/FlightFormView.fxml", true),
    ROUTES("Routes", "admin/RoutesView.fxml", true, Role.ADMIN),
    AIRCRAFT("Aircraft", "admin/AircraftView.fxml", true, Role.ADMIN),
    PROMOTIONS("Promotions", "admin/PromotionsView.fxml", true, Role.ADMIN),
    /** Opened from Customers; not listed in the sidebar. */
    CUSTOMER_PROFILE("Customer profile", "customers/CustomerProfileView.fxml", true),
    /** Opened from Customers (New customer); not listed in the sidebar. */
    CUSTOMER_FORM("New customer", "customers/CustomerFormView.fxml", true),
    /** The same form in edit mode, opened from a customer's profile; not listed in the sidebar. */
    CUSTOMER_EDIT("Edit customer", "customers/CustomerFormView.fxml", true),
    /** Opened from a search result; not listed in the sidebar. */
    FLIGHT_DETAILS("Flight details", "search/FlightDetailsView.fxml", true),
    /** Opened after choosing a seat; not listed in the sidebar. */
    BOOKING_PAYMENT("Payment", "booking/PaymentView.fxml", true),
    /** Shown after a booking is confirmed; not listed in the sidebar. */
    BOOKING_CONFIRMATION("Booking confirmed", "booking/BookingConfirmationView.fxml", true),
    ACCOUNT("My account", "account/AccountView.fxml", true, Role.CUSTOMER, Role.AGENT, Role.ADMIN),
    COMPONENT_DEMO("Components", "demo/ComponentDemoView.fxml", true, Role.CUSTOMER, Role.AGENT, Role.ADMIN);

    /** The system property that turns on development mode; {@code ./gradlew run} sets it, the release JAR doesn't. */
    public static final String DEV_MODE_PROPERTY = "flyres.dev";

    /** Screens for developers only, hidden from the sidebar outside development mode. */
    private static final Set<ViewId> DEVELOPER_ONLY = EnumSet.of(COMPONENT_DEMO);

    private final String title;
    private final String fxml;
    private final boolean inShell;
    private final Set<Role> roles;

    ViewId(String title, String fxml, boolean inShell, Role... roles) {
        this.title = title;
        this.fxml = fxml;
        this.inShell = inShell;
        this.roles = roles.length == 0 ? EnumSet.noneOf(Role.class) : EnumSet.copyOf(Arrays.asList(roles));
    }

    public String title() {
        return title;
    }

    boolean inShell() {
        return inShell;
    }

    String resourcePath() {
        return "/com/flyres/ui/fxml/" + fxml;
    }

    /**
     * The shell screens listed in the sidebar for {@code role}, in order. Developer-only screens appear only in
     * development runs ({@value #DEV_MODE_PROPERTY}{@code =true}, set by {@code ./gradlew run}).
     */
    static List<ViewId> sidebarItems(Role role) {
        return sidebarItems(role, isDevMode());
    }

    /** As {@link #sidebarItems(Role)}, with development mode given explicitly (for tests). */
    static List<ViewId> sidebarItems(Role role, boolean devMode) {
        return Arrays.stream(values())
                .filter(view -> view.inShell && view.roles.contains(role))
                .filter(view -> devMode || !DEVELOPER_ONLY.contains(view))
                .toList();
    }

    /** True when the app runs in development mode: {@code -Dflyres.dev=true}. */
    static boolean isDevMode() {
        return Boolean.getBoolean(DEV_MODE_PROPERTY);
    }
}
