package com.flyres.ui.view.customers;

import com.flyres.common.exception.AccessDeniedException;
import com.flyres.common.exception.NotFoundException;
import com.flyres.domain.user.Customer;
import com.flyres.domain.user.CustomerProfile;
import com.flyres.ui.component.Formats;
import com.flyres.ui.component.PaymentRecordTable;
import com.flyres.ui.component.Toasts;
import com.flyres.ui.component.TripTable;
import com.flyres.ui.navigation.ViewContext;
import com.flyres.ui.navigation.ViewId;
import javafx.fxml.FXML;
import javafx.scene.control.Label;

/**
 * &lt;&lt;boundary&gt;&gt; One customer, as an agent sees them: calls
 * {@code CustomerManagementController.getCustomerProfile} once and shows the details card, the trips and
 * the payment records. Edit opens the customer form in edit mode; Back returns to Customers with the same search.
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
    /** The customer on screen, handed to the edit form. */
    private Customer customer;

    public CustomerProfileViewController(ViewContext context) {
        this.context = context;
    }

    @FXML
    private void initialize() {
        tripTable.setEmptyMessage("This customer has no trips yet.");
        paymentTable.setEmptyMessage("No payments recorded for this customer.");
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
        form.editCustomer(customer, returnQuery);
    }

    private void render(CustomerProfile profile) {
        customer = profile.customer();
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
