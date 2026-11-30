package com.flyres.ui.view.account;

import static com.flyres.control.AuthenticationController.CONFIRM_PASSWORD;
import static com.flyres.control.AuthenticationController.CURRENT_PASSWORD;
import static com.flyres.control.AuthenticationController.NEW_PASSWORD;
import static com.flyres.control.CustomerManagementController.EMAIL;
import static com.flyres.control.CustomerManagementController.FIRST_NAME;
import static com.flyres.control.CustomerManagementController.LAST_NAME;
import static com.flyres.control.CustomerManagementController.PHONE;

import com.flyres.common.exception.AccessDeniedException;
import com.flyres.common.exception.NotFoundException;
import com.flyres.common.exception.ValidationException;
import com.flyres.control.CustomerUpdate;
import com.flyres.domain.user.Customer;
import com.flyres.domain.user.User;
import com.flyres.ui.component.FormValidator;
import com.flyres.ui.component.Toasts;
import com.flyres.ui.navigation.ViewContext;
import javafx.fxml.FXML;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;

/**
 * &lt;&lt;boundary&gt;&gt; My account, for every logged-in user. Customers edit their profile with one
 * {@code CustomerManagementController.updateOwnProfile} call; staff see theirs read-only. Change password calls
 * {@code AuthenticationController.changePassword} once. Errors appear inline under their fields.
 */
public class AccountViewController {

    @FXML
    private Label profileHint;
    @FXML
    private VBox profileForm;
    @FXML
    private TextField firstNameField;
    @FXML
    private Label firstNameError;
    @FXML
    private TextField lastNameField;
    @FXML
    private Label lastNameError;
    @FXML
    private TextField emailField;
    @FXML
    private Label emailError;
    @FXML
    private TextField phoneField;
    @FXML
    private Label phoneError;
    @FXML
    private Button saveProfileButton;
    @FXML
    private HBox profileDetails;
    @FXML
    private Label nameLabel;
    @FXML
    private Label emailLabel;
    @FXML
    private Label phoneLabel;
    @FXML
    private Label roleLabel;
    @FXML
    private PasswordField currentPasswordField;
    @FXML
    private Label currentPasswordError;
    @FXML
    private PasswordField newPasswordField;
    @FXML
    private Label newPasswordError;
    @FXML
    private PasswordField confirmPasswordField;
    @FXML
    private Label confirmPasswordError;
    @FXML
    private Button changePasswordButton;

    private final ViewContext context;
    private FormValidator profile;
    private FormValidator password;

    public AccountViewController(ViewContext context) {
        this.context = context;
    }

    @FXML
    private void initialize() {
        profile = new FormValidator()
                .field(FIRST_NAME, firstNameField, firstNameError)
                .field(LAST_NAME, lastNameField, lastNameError)
                .field(EMAIL, emailField, emailError)
                .field(PHONE, phoneField, phoneError);
        password = new FormValidator()
                .field(CURRENT_PASSWORD, currentPasswordField, currentPasswordError)
                .field(NEW_PASSWORD, newPasswordField, newPasswordError)
                .field(CONFIRM_PASSWORD, confirmPasswordField, confirmPasswordError);

        // Cosmetic: the control refuses profile edits from staff anyway.
        boolean editable = context.session().requireUser() instanceof Customer;
        show(profileForm, editable);
        show(profileDetails, !editable);
        profileHint.setText(editable
                ? "Keep your details up to date. Your trips and payments don't change."
                : "Staff details are managed by FlyRes. You can change your password below.");
        showProfile(context.session().requireUser());
    }

    @FXML
    private void onSaveProfile() {
        profile.clearErrors();
        CustomerUpdate update = new CustomerUpdate(firstNameField.getText(), lastNameField.getText(),
                emailField.getText(), phoneField.getText());
        Customer updated;
        try {
            updated = context.backend().customers().updateOwnProfile(context.session().requireUser(), update);
        } catch (ValidationException e) {
            e.getFieldErrors().forEach(profile::showError);
            profile.focusFirstError();
            return;
        } catch (AccessDeniedException | NotFoundException e) {
            Toasts.error(saveProfileButton, e.getMessage());
            return;
        }
        context.session().refreshUser(updated);
        context.router().refreshUser();
        showProfile(updated);
        Toasts.success(saveProfileButton, "Profile saved.");
    }

    @FXML
    private void onChangePassword() {
        password.clearErrors();
        try {
            context.backend().authentication().changePassword(context.session().requireUser(),
                    currentPasswordField.getText(), newPasswordField.getText(), confirmPasswordField.getText());
        } catch (ValidationException e) {
            e.getFieldErrors().forEach(password::showError);
            password.focusFirstError();
            return;
        } catch (AccessDeniedException | NotFoundException e) {
            Toasts.error(changePasswordButton, e.getMessage());
            return;
        }
        currentPasswordField.clear();
        newPasswordField.clear();
        confirmPasswordField.clear();
        Toasts.success(changePasswordButton, "Password changed. Use the new one next time you log in.");
    }

    private void showProfile(User user) {
        firstNameField.setText(user.getFirstName());
        lastNameField.setText(user.getLastName());
        emailField.setText(user.getEmail());
        phoneField.setText(user.getPhone().orElse(""));
        nameLabel.setText(user.getFullName());
        emailLabel.setText(user.getEmail());
        phoneLabel.setText(user.getPhone().orElse("—"));
        roleLabel.setText(user.getRole().displayName());
    }

    private static void show(Node node, boolean visible) {
        node.setVisible(visible);
        node.setManaged(visible);
    }
}
