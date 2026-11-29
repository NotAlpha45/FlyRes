package com.flyres.ui.view.customers;

import com.flyres.common.exception.AccessDeniedException;
import com.flyres.common.exception.BookingException;
import com.flyres.common.exception.NotFoundException;
import com.flyres.domain.booking.PaymentRecord;
import com.flyres.domain.booking.Reservation;
import com.flyres.domain.booking.ReservationDetails;
import com.flyres.domain.booking.ReservationStatus;
import com.flyres.domain.booking.ReservationSummary;
import com.flyres.domain.flight.Flight;
import com.flyres.domain.user.Customer;
import com.flyres.domain.user.CustomerProfile;
import com.flyres.ui.component.ConfirmDialog;
import com.flyres.ui.component.Formats;
import com.flyres.ui.component.PaymentRecordTable;
import com.flyres.ui.component.Toasts;
import com.flyres.ui.component.TripTable;
import com.flyres.ui.navigation.ViewContext;
import com.flyres.ui.navigation.ViewId;
import com.flyres.ui.view.trips.ChangeSeatViewController;
import java.util.List;
import javafx.fxml.FXML;
import javafx.scene.control.Label;

/**
 * &lt;&lt;boundary&gt;&gt; One customer, as an agent sees them: calls
 * {@code CustomerManagementController.getCustomerProfile} once and shows the details card, the trips and
 * the payment records. From here an agent acts on the customer's behalf:
 * <ul>
 *   <li><b>Book a flight</b> opens the booking flow for this customer (FLY-15);</li>
 *   <li><b>Cancel</b> and <b>Change seat</b> on an upcoming trip call {@code BookingController} as the agent;</li>
 *   <li><b>Edit</b> opens the customer form in edit mode.</li>
 * </ul>
 * Back returns to Customers with the same search.
 */
public class CustomerProfileViewController {

    @FXML
    private Label nameLabel;
    @FXML
    private Label emailLabel;
    @FXML
    private Label phoneLabel;
    @FXML
    private Label sinceLabel;
    @FXML
    private Label tripsTitle;
    @FXML
    private TripTable tripTable;
    @FXML
    private Label paymentsTitle;
    @FXML
    private PaymentRecordTable paymentTable;

    private final ViewContext context;
    /** The Customers search to restore on Back. */
    private String returnQuery = "";
    /** The profile on screen: the customer for Edit and Book a flight, the payments for the cancel dialog. */
    private CustomerProfile shown;

    public CustomerProfileViewController(ViewContext context) {
        this.context = context;
    }

    @FXML
    private void initialize() {
        tripTable.setEmptyMessage("This customer has no trips yet.");
        paymentTable.setEmptyMessage("No payments recorded for this customer.");
        // Upcoming trips only; the control refuses the others anyway.
        tripTable.addActionColumn("Change seat", CustomerProfileViewController::isUpcoming, this::changeSeat);
        tripTable.addActionColumn("Cancel", CustomerProfileViewController::isUpcoming, this::cancelTrip);
    }

    /** Loads and shows customer {@code customerId}; goes back to Customers if they can't be shown. */
    public void showCustomer(long customerId, String returnQuery) {
        this.returnQuery = returnQuery == null ? "" : returnQuery;
        CustomerProfile profile;
        try {
            profile = context.backend().customers().getCustomerProfile(context.session().requireUser(), customerId);
        } catch (NotFoundException | AccessDeniedException e) {
            // Toast first: the toast layer outlives the screen change.
            Toasts.error(nameLabel, e.getMessage());
            onBack();
            return;
        }
        render(profile);
    }

    @FXML
    private void onBack() {
        CustomerListViewController list = context.router().goTo(ViewId.CUSTOMERS);
        list.restoreSearch(returnQuery);
    }

    @FXML
    private void onEdit() {
        CustomerFormViewController form = context.router().goTo(ViewId.CUSTOMER_EDIT);
        form.editCustomer(shown.customer(), returnQuery);
    }

    /** Starts the "on behalf of" booking flow: the search screen shows "Booking for …" until it ends. */
    @FXML
    private void onBookFlight() {
        context.session().startBookingFor(shown.customer());
        context.router().goTo(ViewId.FLIGHT_SEARCH);
    }

    private void changeSeat(ReservationSummary trip) {
        long customerId = shown.customer().getId();
        String query = returnQuery;
        ReservationDetails details;
        try {
            details = context.backend().booking().getReservation(context.session().requireUser(),
                    trip.reservation().getId());
        } catch (NotFoundException | AccessDeniedException e) {
            Toasts.error(nameLabel, e.getMessage());
            showCustomer(customerId, query);
            return;
        }
        ChangeSeatViewController changeSeat = context.router().goTo(ViewId.CHANGE_SEAT);
        changeSeat.showTrip(details, () -> {
            CustomerProfileViewController profile = context.router().goTo(ViewId.CUSTOMER_PROFILE);
            profile.showCustomer(customerId, query);
        });
    }

    /** Asks for confirmation, stating the exact refund, then cancels the trip with one control call. */
    private void cancelTrip(ReservationSummary trip) {
        Reservation reservation = trip.reservation();
        Flight flight = reservation.getFlight();
        String refund = Formats.money(reservation.getAmountCents());
        String card = cardFor(reservation.getConfirmationCode());
        boolean confirmed = ConfirmDialog.show(tripTable, "Cancel this trip?",
                "Cancel " + shown.customer().getFullName() + "'s trip " + flight.getFlightNumber() + " "
                        + flight.getRoute().origin().code() + " → " + flight.getRoute().destination().code() + " on "
                        + Formats.dateTime(flight.getDepartureTime()) + "? " + refund + " will be refunded in full"
                        + card + ".",
                "Cancel trip");
        if (!confirmed) {
            return;
        }
        long customerId = shown.customer().getId();
        try {
            context.backend().booking().cancelReservation(context.session().requireUser(), reservation.getId());
            Toasts.success(nameLabel, "Trip cancelled. " + refund + " refunded.");
        } catch (BookingException | NotFoundException | AccessDeniedException e) {
            // Stale screen (already cancelled, or departed meanwhile): say why and show the profile as it is now.
            Toasts.error(nameLabel, e.getMessage());
        }
        showCustomer(customerId, returnQuery);
    }

    private String cardFor(String confirmationCode) {
        List<PaymentRecord> payments = shown.payments();
        return payments.stream()
                .filter(payment -> payment.confirmationCode().equals(confirmationCode))
                .findFirst()
                .map(payment -> " to the card ending " + payment.cardLast4())
                .orElse("");
    }

    private static boolean isUpcoming(ReservationSummary trip) {
        return trip.status() == ReservationStatus.CONFIRMED;
    }

    private void render(CustomerProfile profile) {
        shown = profile;
        Customer customer = profile.customer();
        nameLabel.setText(customer.getFullName());
        emailLabel.setText(customer.getEmail());
        phoneLabel.setText(customer.getPhone().orElse("—"));
        sinceLabel.setText(Formats.date(customer.getCreatedAt().toLocalDate()));

        tripsTitle.setText("Trips (" + profile.reservations().size() + ")");
        tripTable.getItems().setAll(profile.reservations());
        paymentsTitle.setText("Payments (" + profile.payments().size() + ")");
        paymentTable.getItems().setAll(profile.payments());
    }
}
