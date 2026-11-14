package net.yupol.transmissionremote.app.server;

import android.app.AlertDialog;
import android.content.DialogInterface;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputFilter;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.MenuInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.Spinner;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import com.google.api.client.repackaged.com.google.common.base.Strings;

import net.yupol.transmissionremote.app.OnBackPressedListener;
import net.yupol.transmissionremote.app.R;

import org.apache.commons.lang3.ArrayUtils;
import org.apache.commons.lang3.StringUtils;

public class ServerDetailsFragment extends Fragment implements OnBackPressedListener {

    public static final String ARGUMENT_SERVER = "argument_server";
    private static final int DEFAULT_PORT = 9091;
    private static final int DEFAULT_DELUGE_PORT = 8112;
    private static final int DEFAULT_HTTPS_PORT = 443;
    private static final String KEY_IS_AUTH_ENABLED = "key_is_auth_enabled";
    private static final String CHARS_TO_STRIP_RPC = "/";
    private static final String PROTOCOL_HTTP = "http";
    private static final String PROTOCOL_HTTPS = "https";
    private static final String[] PROTOCOLS = { PROTOCOL_HTTP, PROTOCOL_HTTPS };

    private boolean isAuthEnabled = false;

    private EditText serverNameEdit;
    private Spinner protocolSpinner;
    private Spinner backendSpinner;
    private View delugeHint;
    private View delugePasswordLayout;
    private View passwordLayout;
    private EditText delugePasswordEdit;
    private EditText hostNameEdit;
    private EditText portNumberEdit;
    private CheckBox selfSignedSslCheckbox;
    private CheckBox authCheckBox;
    private EditText userNameEdit;
    private EditText passwordEdit;
    private EditText rpcUrlEdit;

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setHasOptionsMenu(getServerArgument() != null);
    }

    @Override
    public View onCreateView(LayoutInflater inflater, ViewGroup container, Bundle savedInstanceState) {
        View view = inflater.inflate(R.layout.server_details_fragment, container, false);

        serverNameEdit = view.findViewById(R.id.server_name_edit_text);
        backendSpinner = view.findViewById(R.id.backend_spinner);
        delugeHint = view.findViewById(R.id.deluge_connection_hint);
        delugePasswordLayout = view.findViewById(R.id.deluge_password_layout);
        passwordLayout = view.findViewById(R.id.password_layout);
        delugePasswordEdit = view.findViewById(R.id.deluge_password_edit_text);
        protocolSpinner = view.findViewById(R.id.protocol_spinner);
        hostNameEdit = view.findViewById(R.id.host_edit_text);
        portNumberEdit = view.findViewById(R.id.port_edit_text);
        selfSignedSslCheckbox = view.findViewById(R.id.self_signed_ssl_checkbox);
        authCheckBox = view.findViewById(R.id.aunthentication_checkbox);
        userNameEdit = view.findViewById(R.id.user_name_edit_text);
        passwordEdit = view.findViewById(R.id.password_edit_text);
        rpcUrlEdit = view.findViewById(R.id.rpc_url_edit_text);
        Button defaultRpcUrlBtn = view.findViewById(R.id.default_rpc_url_button);
        defaultRpcUrlBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                rpcUrlEdit.setText(defaultRpcUrl(getUiBackend()));
            }
        });

        ArrayAdapter<String> protocolAdapter = new ArrayAdapter<>(
                requireContext(), android.R.layout.simple_spinner_item, PROTOCOLS);
        protocolAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        protocolSpinner.setAdapter(protocolAdapter);
        ArrayAdapter<String> backendAdapter = new ArrayAdapter<>(requireContext(),
                android.R.layout.simple_spinner_item,
                new String[]{getString(R.string.server_backend_transmission), getString(R.string.server_backend_deluge)});
        backendAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        backendSpinner.setAdapter(backendAdapter);

        portNumberEdit.setFilters(new InputFilter[]{PortNumberFilter.instance()});

        authCheckBox.setChecked(isAuthEnabled);
        updateAuth(isAuthEnabled);

        authCheckBox.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                updateAuth(authCheckBox.isChecked());
            }
        });

        final Server server = getServerArgument();
        backendSpinner.setSelection(server != null && server.getBackend() == Server.Backend.DELUGE ? 1 : 0);
        backendSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            private Server.Backend previous = server == null ? Server.Backend.TRANSMISSION : server.getBackend();
            @Override
            public void onItemSelected(AdapterView<?> parent, View selected, int position, long id) {
                Server.Backend backend = getUiBackend();
                if (backend != previous) {
                    if (getUiRpcUrl().equals(defaultRpcUrl(previous))) rpcUrlEdit.setText(defaultRpcUrl(backend));
                    if (getUiPort() == defaultPort(previous)) portNumberEdit.setText(String.valueOf(defaultPort(backend)));
                    previous = backend;
                }
                updateBackendUI();
            }
            @Override public void onNothingSelected(AdapterView<?> parent) {}
        });
        rpcUrlEdit.setText(server != null ? server.getRpcUrl() : Server.DEFAULT_RPC_URL);

        serverNameEdit.addTextChangedListener(new ClearErrorTextWatcher(serverNameEdit));
        delugePasswordEdit.addTextChangedListener(new ClearErrorTextWatcher(delugePasswordEdit));
        hostNameEdit.addTextChangedListener(new ClearErrorTextWatcher(hostNameEdit));
        portNumberEdit.addTextChangedListener(new ClearErrorTextWatcher(portNumberEdit));

        protocolSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                boolean isHttps = PROTOCOL_HTTPS.equals(protocolSpinner.getSelectedItem());
                selfSignedSslCheckbox.setEnabled(isHttps);
                if (server == null) { // only if creating new server
                    int port = getUiPort();
                    if (isHttps) {
                        if (port == defaultPort(getUiBackend()))
                            portNumberEdit.setText(String.valueOf(DEFAULT_HTTPS_PORT));
                    } else {
                        if (port == DEFAULT_HTTPS_PORT)
                            portNumberEdit.setText(String.valueOf(defaultPort(getUiBackend())));
                    }
                }
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {}
        });

        updateUI(server);

        return view;
    }

    @Override
    public void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putBoolean(KEY_IS_AUTH_ENABLED, isAuthEnabled);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        if (savedInstanceState != null && savedInstanceState.containsKey(KEY_IS_AUTH_ENABLED)) {
            isAuthEnabled = savedInstanceState.getBoolean(KEY_IS_AUTH_ENABLED);
            updateAuth(isAuthEnabled);
        }
    }

    @Override
    public void onCreateOptionsMenu(@NonNull Menu menu, MenuInflater inflater) {
        inflater.inflate(R.menu.server_details_menu, menu);
    }

    @Override
    public boolean onBackPressed() {
        if (hasChanges()) {
            askForSave();
            return true;
        }
        return false;
    }

    public Server getNewServer() {
        if (!checkValidity())
            return null;

        Server server;
        if (isAuthEnabled) {
            server = new Server(getUiName(), getUiHost(), getUiPort(), getUiUserName(), getUiPassword());
        } else {
            server = new Server(getUiName(), getUiHost(), getUiPort());
        }
        server.setRpcUrl(getUiRpcUrl());
        server.setBackend(getUiBackend());
        server.setDelugeWebPassword(delugePasswordEdit.getText().toString());
        server.setUseHttps(getUiUseHttps());
        server.setTrustSelfSignedSslCert(getUiTrustSelfSignedCert());

        return server;
    }

    public Server getServerArgument() {
        Server server = null;
        if (getArguments() != null)
            server = getArguments().getParcelable(ARGUMENT_SERVER);
        return server;
    }

    public boolean saveServer() {
        Server server = getServerArgument();
        if (server == null) {
            throw new IllegalStateException("No server argument, can't save server");
        }

        if (!checkValidity()) return false;

        server.setName(getUiName());
        server.setBackend(getUiBackend());
        server.setDelugeWebPassword(delugePasswordEdit.getText().toString());
        server.setHost(getUiHost());
        server.setPort(getUiPort());
        server.setAuthenticationEnabled(isAuthEnabled);
        server.setUserName(getUiUserName());
        server.setPassword(getUiPassword());
        server.setRpcUrl(getUiRpcUrl());
        server.setUseHttps(getUiUseHttps());
        server.setTrustSelfSignedSslCert(getUiTrustSelfSignedCert());

        // clear redirect location after each sever settings change
        server.setRedirectLocation(null);
        return true;
    }

    public boolean hasChanges() {
        Server server = getServerArgument();
        if (server == null) {
            return true;
        }
        if (!getUiName().equals(server.getName()))
            return true;
        if (getUiBackend() != server.getBackend())
            return true;
        if (!delugePasswordEdit.getText().toString().equals(Strings.nullToEmpty(server.getDelugeWebPassword())))
            return true;
        if (!getUiHost().equals(server.getHost()))
            return true;
        if (getUiPort() != server.getPort())
            return true;
        if (isAuthEnabled != server.isAuthenticationEnabled())
            return true;
        if (!getUiUserName().equals(Strings.nullToEmpty(server.getUserName())))
            return true;
        if (!getUiPassword().equals(Strings.nullToEmpty(server.getPassword())))
            return true;
        if (!getUiRpcUrl().equals(server.getRpcUrl()))
            return true;
        if (getUiUseHttps() != server.useHttps())
            return true;
        return getUiTrustSelfSignedCert() != server.getTrustSelfSignedSslCert();
    }

    private void discardChanges() {
        Server server = getServerArgument();
        if (server == null) return;
        backendSpinner.setSelection(server.getBackend() == Server.Backend.DELUGE ? 1 : 0);
        delugePasswordEdit.setText(Strings.nullToEmpty(server.getDelugeWebPassword()));
        if (!getUiName().equals(server.getName())) {
            serverNameEdit.setText(server.getName());
        }
        if (!getUiHost().equals(server.getHost())) {
            hostNameEdit.setText(server.getHost());
        }
        int port = server.getPort();
        if (getUiPort() != port) {
            portNumberEdit.setText(port >= 0 ? String.valueOf(server.getPort()) : "");
        }
        if (isAuthEnabled != server.isAuthenticationEnabled()) {
            isAuthEnabled = server.isAuthenticationEnabled();
            authCheckBox.setChecked(isAuthEnabled);
        }
        if (!getUiUserName().equals(Strings.nullToEmpty(server.getUserName()))) {
            userNameEdit.setText(Strings.nullToEmpty(server.getUserName()));
        }
        if (!getUiPassword().equals(Strings.nullToEmpty(server.getPassword()))) {
            passwordEdit.setText(Strings.nullToEmpty(server.getPassword()));
        }
        if (!getUiRpcUrl().equals(server.getRpcUrl())) {
            rpcUrlEdit.setText(server.getRpcUrl());
        }
        if (getUiUseHttps() != server.useHttps()) {
            protocolSpinner.setSelection(ArrayUtils.indexOf(PROTOCOLS, server.useHttps() ? PROTOCOL_HTTPS : PROTOCOL_HTTP));
        }
        if (getUiTrustSelfSignedCert() != server.getTrustSelfSignedSslCert()) {
            selfSignedSslCheckbox.setChecked(server.getTrustSelfSignedSslCert());
        }
    }

    private void updateUI(Server server) {
        if (server == null) {
            serverNameEdit.setText("");
            protocolSpinner.setSelection(0);
            hostNameEdit.setText("");
            portNumberEdit.setText(String.valueOf(DEFAULT_PORT));
            selfSignedSslCheckbox.setChecked(false);
            userNameEdit.setText("");
            passwordEdit.setText("");
            rpcUrlEdit.setText(Server.DEFAULT_RPC_URL);
        } else {
            serverNameEdit.setText(server.getName());
            protocolSpinner.setSelection(server.useHttps() ? 1 : 0);
            hostNameEdit.setText(server.getHost());
            int port = server.getPort();
            portNumberEdit.setText(port >= 0 ? String.valueOf(port) : "");
            selfSignedSslCheckbox.setChecked(server.getTrustSelfSignedSslCert());
            updateAuth(server.isAuthenticationEnabled());
            userNameEdit.setText(server.getUserName());
            passwordEdit.setText(server.getPassword());
            rpcUrlEdit.setText(server.getRpcUrl());
            delugePasswordEdit.setText(Strings.nullToEmpty(server.getDelugeWebPassword()));
        }
        updateBackendUI();
    }

    private void askForSave() {
        new AlertDialog.Builder(getContext())
                .setMessage(R.string.save_changes_question)
                .setPositiveButton(R.string.save_changes_save, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        if (saveServer()) getActivity().onBackPressed();
                    }
                })
                .setNegativeButton(R.string.save_changes_discard, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        discardChanges();
                        getActivity().onBackPressed();
                    }
        }).create().show();
    }

    private String getUiName() {
        return serverNameEdit.getText().toString().trim();
    }

    private String getUiHost() {
        String host = hostNameEdit.getText().toString().trim();
        return host.replaceFirst("(?i)^http(s)?://", "");
    }

    private int getUiPort() {
        String portStr = portNumberEdit.getText().toString().trim();
        if (portStr.isEmpty()) return -1;

        try {
            return Integer.parseInt(portStr);
        } catch (NumberFormatException e) {
            return getUiUseHttps() ? DEFAULT_HTTPS_PORT : DEFAULT_PORT;
        }
    }

    private String getUiUserName() {
        return userNameEdit.getText().toString().trim();
    }

    private String getUiPassword() {
        return passwordEdit.getText().toString().trim();
    }

    private String getUiRpcUrl() {
        return StringUtils.stripEnd(StringUtils.stripStart(rpcUrlEdit.getText().toString(), CHARS_TO_STRIP_RPC), CHARS_TO_STRIP_RPC);
    }

    private boolean getUiUseHttps() {
        return PROTOCOL_HTTPS.equals(protocolSpinner.getSelectedItem());
    }

    private boolean getUiTrustSelfSignedCert() {
        return selfSignedSslCheckbox.isChecked();
    }

    private boolean checkValidity() {
        if (TextUtils.getTrimmedLength(serverNameEdit.getText()) == 0) {
            serverNameEdit.setError(getString(R.string.server_name_error_message));
            return false;
        }
        if (TextUtils.getTrimmedLength(hostNameEdit.getText()) == 0) {
            hostNameEdit.setError(getString(R.string.host_name_error_message));
            return false;
        }
        if (getUiBackend() == Server.Backend.DELUGE && delugePasswordEdit.getText().length() == 0) {
            delugePasswordEdit.setError(getString(R.string.deluge_web_password_required));
            return false;
        }

        return true;
    }

    private Server.Backend getUiBackend() {
        return backendSpinner.getSelectedItemPosition() == 1 ? Server.Backend.DELUGE : Server.Backend.TRANSMISSION;
    }

    private static int defaultPort(Server.Backend backend) {
        return backend == Server.Backend.DELUGE ? DEFAULT_DELUGE_PORT : DEFAULT_PORT;
    }

    private static String defaultRpcUrl(Server.Backend backend) {
        return backend == Server.Backend.DELUGE ? Server.DEFAULT_DELUGE_RPC_URL : Server.DEFAULT_RPC_URL;
    }

    private void updateBackendUI() {
        boolean deluge = getUiBackend() == Server.Backend.DELUGE;
        delugeHint.setVisibility(deluge ? View.VISIBLE : View.GONE);
        delugePasswordLayout.setVisibility(deluge ? View.VISIBLE : View.GONE);
        authCheckBox.setText(deluge ? R.string.deluge_proxy_authentication : R.string.authentication);
    }

    private void updateAuth(boolean isEnabled) {
        isAuthEnabled = isEnabled;
        authCheckBox.setChecked(isEnabled);
        userNameEdit.setEnabled(isEnabled);
        passwordLayout.setEnabled(isEnabled);
    }

    private static class ClearErrorTextWatcher implements TextWatcher {

        private final EditText editText;

        public ClearErrorTextWatcher(EditText editText) {
            this.editText = editText;
        }

        @Override
        public void beforeTextChanged(CharSequence s, int start, int count, int after) {}

        @Override
        public void onTextChanged(CharSequence s, int start, int before, int count) {}

        @Override
        public void afterTextChanged(Editable editable) {
            editText.setError(null);
        }
    }
}
