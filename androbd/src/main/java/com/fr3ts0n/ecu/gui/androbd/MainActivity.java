/*
 * (C) Copyright 2015 by fr3ts0n <erwin.scheuch-heilig@gmx.at>
 *
 * This program is free software; you can redistribute it and/or
 * modify it under the terms of the GNU General Public License as
 * published by the Free Software Foundation; either version 2 of
 * the License, or (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 * You should have received a copy of the GNU General Public License
 * along with this program; if not, write to the Free Software
 * Foundation, Inc., 59 Temple Place, Suite 330, Boston,
 * MA 02111-1307 USA
 */

package com.fr3ts0n.ecu.gui.androbd;

import static android.bluetooth.BluetoothDevice.ADDRESS_TYPE_PUBLIC;
import static android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.SearchManager;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Message;
import android.preference.PreferenceManager;
import android.util.SparseBooleanArray;
import android.view.ActionMode;
import android.view.Menu;
import android.view.MenuInflater;
import android.view.MenuItem;
import android.view.View;
import android.view.Window;
import android.view.ViewGroup;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.ViewCompat;
import android.view.WindowManager;
import android.widget.AbsListView;
import android.widget.AdapterView;
import android.widget.Button;
import android.widget.ListView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;
import android.window.OnBackInvokedCallback;

import androidx.appcompat.app.ActionBar;
import androidx.appcompat.app.AppCompatDelegate;
import androidx.core.app.ActivityCompat;
import androidx.core.content.FileProvider;

import com.fr3ts0n.androbd.plugin.Plugin;
import com.fr3ts0n.androbd.plugin.mgr.PluginManager;
import com.fr3ts0n.ecu.EcuCodeItem;
import com.fr3ts0n.ecu.EcuDataItem;
import com.fr3ts0n.ecu.EcuDataItems;
import com.fr3ts0n.ecu.metrics.VehicleMetrics;
import com.fr3ts0n.ecu.prot.obd.DemoVehicle;
import com.fr3ts0n.ecu.EcuDataPv;
import com.fr3ts0n.ecu.prot.obd.ElmProt;
import com.fr3ts0n.ecu.prot.obd.ObdProt;
import com.fr3ts0n.pvs.ProcessVar;
import com.fr3ts0n.pvs.PvChangeEvent;
import com.fr3ts0n.pvs.PvChangeListener;
import com.fr3ts0n.pvs.PvList;

import java.beans.PropertyChangeEvent;
import java.beans.PropertyChangeListener;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.Timer;
import java.util.TimerTask;
import java.util.TreeSet;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.logging.FileHandler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import java.util.logging.SimpleFormatter;

/**
 * Main Activity for AndrOBD app
 */
public class MainActivity extends PluginManager
        implements PvChangeListener,
        AdapterView.OnItemLongClickListener,
        PropertyChangeListener,
        SharedPreferences.OnSharedPreferenceChangeListener,
        AbsListView.MultiChoiceModeListener
{
    /**
     * Key names for preferences
     */
    public static final String DEVICE_NAME = "device_name";
    public static final String TOAST = "toast";
    public static final String PREF_AUTOHIDE = "autohide_toolbar";
    public static final String PREF_FULLSCREEN = "full_screen";
    public static final String PREF_AUTOHIDE_DELAY = "autohide_delay";
    /**
     * Message types sent from the BluetoothChatService Handler
     */
    public static final int MESSAGE_STATE_CHANGE = 1;
    public static final int MESSAGE_FILE_READ = 2;
    public static final int MESSAGE_DEVICE_NAME = 4;
    public static final int MESSAGE_TOAST = 5;
    public static final int MESSAGE_UPDATE_VIEW = 7;
    public static final int MESSAGE_TOOLBAR_VISIBLE = 12;
    /**
     * Mapping list from Plugin.CsvField to EcuDataPv.key
     */
    static final Object[] csvFidMap =
    {
        EcuDataPv.FID_MNEMONIC,
        EcuDataPv.FIELDS[EcuDataPv.FID_DESCRIPT],
        EcuDataPv.FID_MIN,
        EcuDataPv.FID_MAX,
        EcuDataPv.FIELDS[EcuDataPv.FID_UNITS]
    };
    private static final String DEVICE_ADDRESS = "device_address";
    private static final String DEVICE_PORT = "device_port";
    private static final String MEASURE_SYSTEM = "measure_system";
    /** legacy boolean preference key, kept only to migrate existing users' choice */
    private static final String NIGHT_MODE = "night_mode";
    /** tri-state theme preference key: "system", "light" or "dark" */
    private static final String THEME_MODE = "theme_mode";
    private static final String ELM_ADAPTIVE_TIMING = "adaptive_timing_mode";
    private static final String ELM_RESET_ON_NRC = "elm_reset_on_nrc";
    private static final String PREF_USE_LAST = "USE_LAST_SETTINGS";
    private static final String PREF_OVERLAY = "toolbar_overlay";
    private static final String PREF_DATA_DISABLE_MAX = "data_disable_max";
    private static final int MESSAGE_FILE_WRITTEN = 3;
    protected static final int MESSAGE_DATA_ITEMS_CHANGED = 6;
    private static final int MESSAGE_OBD_STATE_CHANGED = 8;
    private static final int MESSAGE_OBD_NUMCODES = 9;
    private static final int MESSAGE_OBD_ECUS = 10;
    private static final int MESSAGE_OBD_NRC = 11;
    private static final String TAG = "AndrOBD";
    /**
     * internal Intent request codes
     */
    private static final int REQUEST_CONNECT_DEVICE_SECURE = 1;
    private static final int REQUEST_CONNECT_DEVICE_INSECURE = 2;
    private static final int REQUEST_ENABLE_BT = 3;
    private static final int REQUEST_SELECT_FILE = 4;
    private static final int REQUEST_SETTINGS = 5;
    private static final int REQUEST_CONNECT_DEVICE_USB = 6;
    private static final int REQUEST_GRAPH_DISPLAY_DONE = 7;
    private static final int REQUEST_BT_PERMISSIONS = 8;
    private static final int REQUEST_NOTIFICATIONS = 9;
    /** main panel of the home screen, null while another screen is shown */
    private VehiclePanel panel = null;
    /** number of PIDs of the vehicle the polling of the panel was limited for */
    private int panelPidCount = -1;
    /** the misfire screen is shown */
    private boolean misfireScreen = false;
    /** list of the misfire counts */
    private MisfireItemAdapter mMisfireAdapter;
    /** "Start" was pressed without the Bluetooth permission: connect once it is granted */
    private boolean startAfterPermission = false;
    /**
     * Android allows only ONE permission request at a time and answers any further one at once
     * with an empty result ("cancelled"). Never start a second request while one is open.
     */
    private boolean permissionRequestPending = false;
    /** the notification permission is asked for once per start only */
    private boolean notificationPermissionAsked = false;
    /**
     * app exit parameters
     */
    private static final int EXIT_TIMEOUT = 2500;
    /**
     * time between display updates to represent data changes
     */
    private static final int DISPLAY_UPDATE_TIME = 250;
    private static final String LOG_MASTER = "log_master";
    private static final String KEEP_SCREEN_ON = "keep_screen_on";
    private static final String ELM_CUSTOM_INIT_CMDS = "elm_custom_init_cmds";
    /**
     * Logging
     */
    private static final Logger rootLogger = Logger.getLogger("");
    private static final Logger log = Logger.getLogger(TAG);
    /**
     * Timer for display updates
     */
    private static Timer updateTimer;
    /**
     * empty string set as default parameter
     */
    private static final Set<String> emptyStringSet = new HashSet<>();
    /**
     * Container for Plugin-provided data
     */
    public static PvList mPluginPvs = new PvList();
    /**
     * app preferences ...
     */
    static SharedPreferences prefs;
    /**
     * dialog builder
     */
    private static AlertDialog.Builder dlgBuilder;
    /**
     * Local Bluetooth adapter
     */
    private static BluetoothAdapter mBluetoothAdapter = null;
    /**
     * Name of the connected BT device
     */
    private static String mConnectedDeviceName = null;
    /**
     * menu object
     */
    private static Menu menu;
    /**
     * Data list adapters
     */
    private static ObdItemAdapter mPidAdapter;
    private static VidItemAdapter mVidAdapter;
    private static TidItemAdapter mTidAdapter;
    private static DfcItemAdapter mDfcAdapter;
    private static PluginDataAdapter mPluginDataAdapter;
    private static ObdItemAdapter currDataAdapter;
    /**
     * initial state of bluetooth adapter
     */
    private static boolean initialBtStateEnabled = false;
    /**
     * last time of back key pressed
     */
    private static long lastBackPressTime = 0;
    /**
     * toast for showing exit message
     */
    private static Toast exitToast = null;

    /**
     * Flag to temporarily ignore NRCs
     * This flag ist used to temporarily allow negative OBD responses without issuing an error message.
     * i.e. un-supported mode 0x0A for DFC reading
     */
    private static boolean ignoreNrcs = false;

    /**
     * handler for freeze frame selection
     */
    private final AdapterView.OnItemSelectedListener ff_selected = new AdapterView.OnItemSelectedListener()
    {
        @Override
        public void onItemSelected(AdapterView<?> parent, View view, int position, long id)
        {
            CommService.elm.setFreezeFrame_Id(position);
        }

        @Override
        public void onNothingSelected(AdapterView<?> parent)
        {

        }
    };
    /**
     * Member object for the BT comm services
     */
    private CommService mCommService = null;
    
    /**
     * file helper
     */
    private FileHelper fileHelper;
    /**
     * the local list view
     */
    private View mListView;
    /**
     * current data view mode
     */
    private DATA_VIEW_MODE dataViewMode = DATA_VIEW_MODE.LIST;
    /**
     * AutoHider for the toolbar
     */
    private AutoHider toolbarAutoHider;
    /**
     * ExecutorService for background I/O operations
     */
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    /**
     * log file handler
     */
    private FileHandler logFileHandler;
    /**
     * current OBD service
     */
    private int obdService = ElmProt.OBD_SVC_NONE;
    /**
     * current operating mode
     */
    private MODE mode = MODE.OFFLINE;

    /*
     * Android rebuilds this screen on some changes: day/night (also the automatic dark mode of the
     * phone at sunset), language, split screen. That destroys the activity, and with it the
     * connection. Remember what was running, so that the new screen reconnects on its own: same
     * adapter, same ECU, same list, without asking.
     */
    /** mode before the rebuild, null if the activity was not rebuilt */
    private static MODE modeBeforeRebuild = null;
    /** OBD service (list) shown before the rebuild */
    private static int serviceBeforeRebuild = ObdProt.OBD_SVC_NONE;
    /** title of the list shown before the rebuild */
    private static CharSequence titleBeforeRebuild = null;
    /** reconnecting after a rebuild: use the last adapter and ECU without asking */
    private static boolean resumingConnection = false;
    /** list to show again once the vehicle answers after the reconnect */
    private static int serviceAfterReconnect = ObdProt.OBD_SVC_NONE;
    private static CharSequence titleAfterReconnect = null;
    /** the thread of the demo (only one may run) */
    private static Thread demoThread = null;
    /**
     * Time [ms] a transient ELM state (no data, re-initialisation, ...) may last
     * before it is shown to the user, once vehicle data has been received
     */
    private static final long ELM_STATE_GRACE_MS = 8000;
    /**
     * true once valid vehicle data was received in the current connection
     */
    private boolean elmDataSeen = false;
    /**
     * true while a persistent ELM problem is shown instead of the calm status
     */
    private boolean elmProblemShown = false;
    /**
     * last ELM state waiting for the grace time to expire (null = no timer running)
     */
    private ElmProt.STAT pendingElmState = null;
    /**
     * ELM state as shown in the "ECU connection" line of the home screen
     */
    private ElmProt.STAT ecuDisplayState = ElmProt.STAT.UNDEFINED;
    /**
     * Home screen: "ELM connection" state text (null if home screen is not shown)
     */
    private TextView homeElmState = null;
    /**
     * Home screen: "ECU connection" state text
     */
    private TextView homeEcuState = null;
    /**
     * Home screen: start/stop button
     */
    private TextView homeConnectionToggle = null;
    /**
     * Home screen: demo button
     */
    private TextView homeDemo = null;
    /**
     * Shows the pending ELM state if it persisted for the whole grace time
     */
    private final Runnable showPendingElmState = new Runnable()
    {
        @Override
        public void run()
        {
            ElmProt.STAT state = pendingElmState;
            pendingElmState = null;
            if (state != null && getMode() != MODE.DEMO)
            {
                elmProblemShown = true;
                ecuDisplayState = state;
                setStatus(getElmStateName(state));
                updateHomePanel();
            }
        }
    };
    /**
     * Handle message requests using modern Handler implementation
     * Compatible with both old and new Android versions
     */
    @SuppressLint("HandlerLeak")
    private transient final Handler mHandler = new Handler(Looper.getMainLooper())
    {
        @Override
        public void handleMessage(Message msg)
        {
            try
            {
                PropertyChangeEvent evt;

                // log trace message for received handler notification event
                log.log(Level.FINEST, String.format("Handler notification: %s", msg.toString()));

                switch (msg.what)
                {
                    case MESSAGE_STATE_CHANGE:
                        // log trace message for received handler notification event
                        log.log(Level.FINEST, String.format("State change: %s", msg.toString()));
                        switch ((CommService.STATE) msg.obj)
                        {
                            case CONNECTED:
                                onConnect();
                                break;

                            case CONNECTING:
                                setStatus(R.string.title_connecting);
                                break;

                            default:
                                onDisconnect();
                                break;
                        }
                        updateHomePanel();
                        break;

                    case MESSAGE_FILE_WRITTEN:
                        break;

                    // data has been read - finish up
                    case MESSAGE_FILE_READ:
                        // set listeners for data structure changes
                        setDataListeners();
                        // set adapters data source to loaded list instances
                        mPidAdapter.setPvList(ObdProt.PidPvs);
                        mVidAdapter.setPvList(ObdProt.VidPvs);
                        mTidAdapter.setPvList(ObdProt.VidPvs);
                        mDfcAdapter.setPvList(ObdProt.tCodes);
                        // set OBD data mode to the one selected by input file
                        setObdService(CommService.elm.getService(), getString(R.string.saved_data));
                        // Check if last data selection shall be restored
                        if (obdService == ObdProt.OBD_SVC_DATA)
                        {
                            checkToRestoreLastDataSelection();
                            checkToRestoreLastViewMode();
                        }
                        break;

                    case MESSAGE_DEVICE_NAME:
                        // save the connected device's name
                        mConnectedDeviceName = msg.getData().getString(DEVICE_NAME);
                        Toast.makeText(getApplicationContext(),
                                getString(R.string.connected_to) + mConnectedDeviceName,
                                Toast.LENGTH_SHORT).show();
                        break;

                    case MESSAGE_TOAST:
                        Toast.makeText(getApplicationContext(),
                                msg.getData().getString(TOAST),
                                Toast.LENGTH_SHORT).show();
                        break;

                    case MESSAGE_DATA_ITEMS_CHANGED:
                        PvChangeEvent event = (PvChangeEvent) msg.obj;
                        switch (event.getType())
                        {
                            case PvChangeEvent.PV_ADDED:
                                currDataAdapter.setPvList(currDataAdapter.pvs);
                                try
                                {
                                    if (event.getSource() == ObdProt.PidPvs)
                                    {
                                        // append plugin measurements to data list
                                        currDataAdapter.addAll(mPluginPvs.values());
                                        // Check if last data selection shall be restored
                                        checkToRestoreLastDataSelection();
                                        checkToRestoreLastViewMode();
                                    }
                                } catch (Exception e)
                                {
                                    log.log(Level.FINER, "Error adding PV", e);
                                }
                                break;

                            case PvChangeEvent.PV_CLEARED:
                                currDataAdapter.clear();
                                break;
                        }
                        break;

                    case MESSAGE_UPDATE_VIEW:
                        refreshSensorList();
                        panelTick();
                        updateMisfireHeader();
                        // only lists with live values need redrawing (the others are updated
                        // when their content changes)
                        if (currDataAdapter == mPidAdapter || currDataAdapter == mMisfireAdapter
                            || currDataAdapter == mPluginDataAdapter)
                        {
                            getListView().invalidateViews();
                        }
                        break;

                    // handle state change in OBD protocol
                    case MESSAGE_OBD_STATE_CHANGED:
                        evt = (PropertyChangeEvent) msg.obj;
                        ElmProt.STAT state = (ElmProt.STAT) evt.getNewValue();
                        /*
                         * Show ELM status only in ONLINE mode with an established link. The ELM
                         * protocol object lives longer than a connection, so a late event of the
                         * demo or of a previous connection must not show "Connected: Reading..."
                         * while the new connection is still being set up.
                         */
                        if (isAdapterLinkUp())
                        {
                            showElmState(state);
                        }
                        // reconnected after a rebuild: show the list of before
                        if (state == ElmProt.STAT.ECU_DETECTED
                            && serviceAfterReconnect > ObdProt.OBD_SVC_NONE)
                        {
                            setObdService(serviceAfterReconnect, titleAfterReconnect);
                            serviceAfterReconnect = ObdProt.OBD_SVC_NONE;
                        }
                        // if last selection shall be restored ...
                        else if (istRestoreWanted(PRESELECT.LAST_SERVICE))
                        {
                            if (state == ElmProt.STAT.ECU_DETECTED)
                            {
                                setObdService(prefs.getInt(PRESELECT.LAST_SERVICE.toString(), 0),
                                        null);
                            }
                        }
                        break;

                    // handle change in number of fault codes
                    case MESSAGE_OBD_NUMCODES:
                        evt = (PropertyChangeEvent) msg.obj;
                        setNumCodes((Integer) evt.getNewValue());
                        break;

                    // handle ECU detection event
                    case MESSAGE_OBD_ECUS:
                        evt = (PropertyChangeEvent) msg.obj;
                        selectEcu((Set<Integer>) evt.getNewValue());
                        break;

                    // handle negative result code from OBD protocol
                    case MESSAGE_OBD_NRC:
                        // show error dialog ...
                        if(! ignoreNrcs)
                        {
                            evt = (PropertyChangeEvent) msg.obj;
                            ObdProt.NRC nrc = (ObdProt.NRC) evt.getOldValue();
                            String nrcMsg = (String) evt.getNewValue();
                            switch (nrc.disp)
                            {
                                case ERROR:
                                    dlgBuilder
                                        .setIcon(android.R.drawable.ic_dialog_alert)
                                        .setTitle(R.string.obd_error)
                                        .setMessage(nrcMsg)
                                        .setPositiveButton(null, null)
                                        .show();
                                    break;
                                // Display warning (with confirmation)
                                case WARN:
                                    dlgBuilder
                                        .setIcon(android.R.drawable.ic_dialog_info)
                                        .setTitle(R.string.obd_error)
                                        .setMessage(nrcMsg)
                                        .setPositiveButton(null, null)
                                        .show();
                                    break;
                                // Display notification (no confirmation)
                                case NOTIFY:
                                    Toast.makeText(getApplicationContext(),
                                        nrcMsg,
                                        Toast.LENGTH_SHORT).show();
                                    break;

                                case HIDE:
                                default:
                                    // intentionally ignore
                            }
                        }
                        break;

                    // set toolbar visibility
                    case MESSAGE_TOOLBAR_VISIBLE:
                        Boolean visible = (Boolean) msg.obj;
                        // log action
                        log.fine(String.format("ActionBar: %s", visible ? "show" : "hide"));
                        // set action bar visibility
                        final ActionBar ab = getSupportActionBar();
                        if (ab != null)
                        {
                            if (visible)
                            {
                                ab.show();
                            } else
                            {
                                ab.hide();
                            }
                        }
                        break;
                }
            } catch (Exception ex)
            {
                log.log(Level.SEVERE, "Error in mHandler", ex);
            }
        }
    };

    /**
     * Set fixed PIDs for protocol to specified list of PIDs
     *
     * @param pidNumbers List of PIDs
     */
    public static void setFixedPids(Set<Integer> pidNumbers)
    {
        int[] pids = new int[pidNumbers.size()];
        int i = 0;
        for (Integer pidNum : pidNumbers)
        {
            pids[i++] = pidNum;
        }
        Arrays.sort(pids);
        // set protocol fixed PIDs
        ObdProt.setFixedPid(pids);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState)
    {
        // show the stack trace on screen if the app crashes
        CrashHandler.install(this);

        // instantiate superclass
        super.onCreate(savedInstanceState);

        // Apply locale before anything else
        SettingsActivity.applyLocale(this);

        // get preferences
        prefs = PreferenceManager.getDefaultSharedPreferences(this);
        repairAdapterTypeDefault(prefs);
        // register for later changes
        prefs.registerOnSharedPreferenceChangeListener(this);

        // Overlay feature has to be set before window content is set
        if (prefs.getBoolean(PREF_AUTOHIDE, false)
                && prefs.getBoolean(PREF_OVERLAY, false))
        {
            getWindow().requestFeature(Window.FEATURE_ACTION_BAR_OVERLAY);
        }

        // for compatibility with newer SDK builds
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(PRIORITY_DEFAULT, new OnBackInvokedCallback() {
                @Override
                public void onBackInvoked() {
                    onBackPressed();
                }
            });
        }
        requestWindowFeature(Window.FEATURE_PROGRESS);

        applyThemeMode(false);

        dlgBuilder = new AlertDialog.Builder(this);

        // Set up all data adapters
        mPidAdapter = new ObdItemAdapter(this, R.layout.obd_item, ObdProt.PidPvs);
        mVidAdapter = new VidItemAdapter(this, R.layout.obd_item, ObdProt.VidPvs);
        mTidAdapter = new TidItemAdapter(this, R.layout.obd_item, ObdProt.VidPvs);
        mDfcAdapter = new DfcItemAdapter(this, R.layout.obd_item, ObdProt.tCodes);
        mPluginDataAdapter = new PluginDataAdapter(this, R.layout.obd_item, mPluginPvs);
        mMisfireAdapter = new MisfireItemAdapter(this, R.layout.obd_item, ObdProt.MisfirePvs);
        currDataAdapter = mPidAdapter;
        applyVehicleProfile();

        // get list view
        mListView = getWindow().getLayoutInflater().inflate(R.layout.obd_list, null);

        // Log program startup
        log.info(String.format("%s %s starting",
                getString(R.string.app_name),
                getString(R.string.app_version)));

        // update all settings from preferences
        onSharedPreferenceChanged(prefs, null);

        // set up logging system
        setupLoggers();

        // create file helper instance
        fileHelper = new FileHelper(this);
        // set listeners for data structure changes
        setDataListeners();
        // automate elm status display
        CommService.elm.addPropertyChangeListener(this);

        // set up action bar
        final ActionBar actionBar = getSupportActionBar();
        if (actionBar != null)
        {
            actionBar.setDisplayShowTitleEnabled(true);
            actionBar.show(); // Ensure action bar is visible
        }
        // start automatic toolbar hider
        setAutoHider(prefs.getBoolean(PREF_AUTOHIDE, false));

        // set content view
        showHomeScreen();

        // Ensure menus are properly created and visible
        invalidateOptionsMenu();

        // handle VIEW file intent
        if("android.intent.action.VIEW".equals(getIntent().getAction())) {
            setMode(MODE.FILE);
            Uri uri = getIntent().getData();
            loadDataFromUri(uri);
            return;
        }

        // override comm medium with USB connect intent
        if ("android.hardware.usb.action.USB_DEVICE_ATTACHED".equals(getIntent().getAction()))
        {
            CommService.medium = CommService.MEDIUM.USB;
        }

        // (the notification permission is requested by initSelectedMode, together with the
        //  Bluetooth permissions: two separate requests in a row cancel each other)
        if (modeBeforeRebuild != null)
        {
            resumeAfterRebuild();
        } else
        {
            initSelectedMode();
        }
    }

    /**
     * The activity was rebuilt by Android (day/night, language, ...): continue as before
     */
    private void resumeAfterRebuild()
    {
        MODE wanted = modeBeforeRebuild;
        int service = serviceBeforeRebuild;
        CharSequence title = titleBeforeRebuild;
        modeBeforeRebuild = null;
        serviceBeforeRebuild = ObdProt.OBD_SVC_NONE;
        titleBeforeRebuild = null;
        log.info("resume after rebuild: " + wanted + ", service " + service);
        switch (wanted)
        {
            case DEMO:
                resumingConnection = true;
                setMode(MODE.DEMO);
                if (service > ObdProt.OBD_SVC_NONE)
                {
                    setObdService(service, title);
                }
                break;

            case ONLINE:
                if ((CommService.medium == CommService.MEDIUM.BLUETOOTH
                     || CommService.medium == CommService.MEDIUM.BLE))
                {
                    mBluetoothAdapter = BluetoothAdapter.getDefaultAdapter();
                    if (!hasBluetoothPermissions())
                    {
                        // nothing to resume without the permission
                        initSelectedMode();
                        break;
                    }
                }
                resumingConnection = true;
                serviceAfterReconnect = service;
                titleAfterReconnect = title;
                setMode(MODE.ONLINE);
                break;

            default:
                // offline or a file: the home screen
                break;
        }
    }

    /**
     * Start a permission request, unless one is still open.
     *
     * @return true if the request was started
     */
    private boolean requestPermissionsOnce(java.util.List<String> permissions, int requestCode)
    {
        if (permissionRequestPending || permissions.isEmpty())
        {
            return false;
        }
        permissionRequestPending = true;
        ActivityCompat.requestPermissions(this, permissions.toArray(new String[0]), requestCode);
        return true;
    }

    /**
     * Add the notification permission (API 33+) to a request, once per start
     */
    private void addNotificationPermission(java.util.List<String> permissions)
    {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
            && !notificationPermissionAsked
            && ActivityCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
               != PackageManager.PERMISSION_GRANTED)
        {
            notificationPermissionAsked = true;
            permissions.add(Manifest.permission.POST_NOTIFICATIONS);
        }
    }

    /**
     * Ask for the notification permission on its own (modes which need no Bluetooth permission)
     */
    private void requestNotificationPermissionIfNeeded()
    {
        ArrayList<String> permissions = new ArrayList<>();
        addNotificationPermission(permissions);
        requestPermissionsOnce(permissions, REQUEST_NOTIFICATIONS);
    }

    /**
     * Check the permissions which are needed for Bluetooth / BLE the way they really are now,
     * not the way a permission dialog answered
     */
    private boolean hasBluetoothPermissions()
    {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
        {
            return ActivityCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_SCAN)
                   == PackageManager.PERMISSION_GRANTED
                   && ActivityCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT)
                      == PackageManager.PERMISSION_GRANTED;
        }
        return ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION)
               == PackageManager.PERMISSION_GRANTED;
    }

    /**
     * @return the Bluetooth permissions which are not granted yet
     */
    private ArrayList<String> missingBluetoothPermissions()
    {
        ArrayList<String> missing = new ArrayList<>();
        String[] needed = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
                          ? new String[]{Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT}
                          : new String[]{Manifest.permission.ACCESS_FINE_LOCATION};
        for (String permission : needed)
        {
            if (ActivityCompat.checkSelfPermission(this, permission) != PackageManager.PERMISSION_GRANTED)
            {
                missing.add(permission);
            }
        }
        return missing;
    }

    /**
     * "Start" without the Bluetooth permission: ask for it instead of opening the device list
     * (which Android would stop with a SecurityException)
     *
     * @return true if the permission is missing and was asked for
     */
    private boolean askBluetoothPermissionToStart()
    {
        ArrayList<String> missing = missingBluetoothPermissions();
        if (missing.isEmpty())
        {
            return false;
        }
        startAfterPermission = true;
        requestPermissionsOnce(missing, REQUEST_BT_PERMISSIONS);
        return true;
    }

    /**
     * Initialize selected operation mode mode
     */
    protected void initSelectedMode()
    {
        try
        {
            switch (CommService.medium) {
                case DEMO:
                    setMode(MODE.DEMO);
                    requestNotificationPermissionIfNeeded();
                    break;

                case BLE:
                case BLUETOOTH:
                    // Get local Bluetooth adapter
                    mBluetoothAdapter = BluetoothAdapter.getDefaultAdapter();
                    log.fine("Adapter: " + mBluetoothAdapter);

                    // Collect missing BT/location permissions and request them all at once
                    ArrayList<String> missingPermissions = new ArrayList<>();
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        // API 31+: new Bluetooth permissions replace location for scanning
                        if (ActivityCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_SCAN) != PackageManager.PERMISSION_GRANTED) {
                            log.warning("permission.BLUETOOTH_SCAN missing");
                            missingPermissions.add(Manifest.permission.BLUETOOTH_SCAN);
                        }
                        if (ActivityCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
                            log.warning("permission.BLUETOOTH_CONNECT missing");
                            missingPermissions.add(Manifest.permission.BLUETOOTH_CONNECT);
                        }
                    } else {
                        // API 23-30: location permission required for BT/BLE scan
                        if (ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
                            log.warning("permission.ACCESS_FINE_LOCATION missing");
                            missingPermissions.add(Manifest.permission.ACCESS_FINE_LOCATION);
                        }
                    }
                    if (!missingPermissions.isEmpty()) {
                        // one single request for everything: a second request right after the
                        // first one is cancelled by Android
                        addNotificationPermission(missingPermissions);
                        requestPermissionsOnce(missingPermissions, REQUEST_BT_PERMISSIONS);
                        return;
                    }

                    // If BT is not on, request that it be enabled.
                    if (getMode() != MODE.DEMO && mBluetoothAdapter != null)
                    {
                        // remember initial bluetooth state
                        initialBtStateEnabled = mBluetoothAdapter.isEnabled();
                        if (!initialBtStateEnabled)
                        {
                            // request to enable bluetooth
                            Intent enableIntent = new Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE);
                            startActivityForResult(enableIntent, REQUEST_ENABLE_BT);
                        }
                        else
                        {
                            // last device to be auto-connected?
                            if(istRestoreWanted(PRESELECT.LAST_DEV_ADDRESS))
                            {
                                // auto-connect ...
                                setMode(MODE.ONLINE);
                            }
                            else
                            {
                                // leave "connect" action to the user
                            }
                        }
                    }
                    break;

                case USB:
                case NETWORK:
                    setMode(MODE.ONLINE);
                    requestNotificationPermissionIfNeeded();
                    break;
            }
        }
        catch (Exception ex)
        {
            log.log(Level.WARNING, "initSelectedMode:", ex);
        }
   }

    /**
     * Handler for application start event
     */
    @Override
    public void onStart()
    {
        super.onStart();
    }

    /**
     * Handle permission request results.
     * Retries BT/BLE mode initialisation once the required permissions are granted.
     */
    @Override
    public void onRequestPermissionsResult(int requestCode,
                                           @androidx.annotation.NonNull String[] permissions,
                                           @androidx.annotation.NonNull int[] grantResults)
    {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        permissionRequestPending = false;

        // an empty result means the request was cancelled (e.g. interrupted by another one).
        // It is no answer: asking again from here made the start loop endlessly.
        if (grantResults.length == 0)
        {
            log.warning("permission request " + requestCode + " was cancelled");
            return;
        }

        if (requestCode == REQUEST_BT_PERMISSIONS)
        {
            boolean wantedToStart = startAfterPermission;
            startAfterPermission = false;
            // decide by the real permission state, not only by the answer
            if (hasBluetoothPermissions())
            {
                if (wantedToStart)
                {
                    mBluetoothAdapter = BluetoothAdapter.getDefaultAdapter();
                    setMode(MODE.ONLINE);
                } else
                {
                    initSelectedMode();
                }
            }
            else
            {
                Toast.makeText(this, R.string.permission_bluetooth_denied, Toast.LENGTH_LONG).show();
                // denied for good: Android shows no question any more, only the app settings help
                boolean askedForGood = false;
                for (String permission : permissions)
                {
                    if (!ActivityCompat.shouldShowRequestPermissionRationale(this, permission))
                    {
                        askedForGood = true;
                    }
                }
                if (wantedToStart && askedForGood)
                {
                    startActivity(new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                             Uri.fromParts("package", getPackageName(), null)));
                }
            }
        }
    }

    @Override protected void onPause()
    {
        super.onPause();

        // stop data display update timer
        updateTimer.cancel();
        
        // Clean up resources to prevent memory leaks
        ModernUiUtils.optimizeListView(getListView());
    }

    @Override protected void onResume()
    {
        // Apply locale on resume (in case it was changed in settings)
        SettingsActivity.applyLocale(this);

        // set up data display update timer
        updateTimer = new Timer();
        final TimerTask updateTask = new TimerTask()
        {
            @Override
            public void run()
            {
                /* forward message to update the view */
                Message msg = mHandler.obtainMessage(MainActivity.MESSAGE_UPDATE_VIEW);
                mHandler.sendMessage(msg);
            }
        };
        updateTimer.schedule(updateTask, 0, DISPLAY_UPDATE_TIME);

        super.onResume();
    }

    /*
     * (non-Javadoc)
     *
     * @see android.app.Activity#onDestroy()
     */
    @SuppressLint("MissingPermission")
    @Override
    protected void onDestroy()
    {
        // rebuilt by Android (day/night, language, ...): the new activity continues the connection
        boolean rebuilding = isChangingConfigurations();
        if (rebuilding)
        {
            modeBeforeRebuild = mode;
            serviceBeforeRebuild = obdService;
            ActionBar bar = getSupportActionBar();
            titleBeforeRebuild = bar != null ? bar.getTitle() : null;
        } else
        {
            modeBeforeRebuild = null;
            resumingConnection = false;
        }

        // Stop toolbar hider thread
        setAutoHider(false);

        try
        {
            // Reduce ELM power consumption by setting it to sleep
            CommService.elm.goToSleep();
            // wait until message is out ...
            Thread.sleep(100, 0);
        } catch (InterruptedException e)
        {
            // do nothing
            log.log(Level.FINER, e.getLocalizedMessage());
        }

        /* don't listen to ELM data changes any more */
        removeDataListeners();
        // don't listen to ELM property changes any more
        CommService.elm.removePropertyChangeListener(this);

        // stop demo service if it was started
        setMode(MODE.OFFLINE);

        // stop communication service
        if (mCommService != null)
        {
            mCommService.stop();
        }
        
        // if bluetooth adapter was switched OFF before ...
        if (!rebuilding && mBluetoothAdapter != null && !initialBtStateEnabled)
        {
            // ... turn it OFF again
            mBluetoothAdapter.disable();
        }

        log.info(String.format("%s %s finished",
                getString(R.string.app_name),
                getString(R.string.app_version)));

        /* remove log file handler, if available (file access was granted) */
        if (logFileHandler != null) logFileHandler.close();
        Logger.getLogger("").removeHandler(logFileHandler);

        // Shut down the background executor
        executor.shutdown();

        // Clean up view hierarchy
        ModernUiUtils.cleanupViewHierarchy(findViewById(android.R.id.content));

        super.onDestroy();
    }

    @Override
    public void setContentView(int layoutResID)
    {
        setContentView(getLayoutInflater().inflate(layoutResID, null));
    }

    @Override
    public void setContentView(View view)
    {
        /*
         * The system must not pad any view of the content: that is done below, measured on the
         * screen. Without this the first content got the padding of the system AND ours (the
         * home screen was pushed down at the first start), while content which is set later
         * got none of the system (tiles under the toolbar).
         */
        ViewCompat.setOnApplyWindowInsetsListener(view, (v, insets) -> WindowInsetsCompat.CONSUMED);
        super.setContentView(view);
        getListView().setOnTouchListener(toolbarAutoHider);
        keepContentInsideSystemBars();
    }

    /** the content frame of the window, once the layout listener for the system bars is set up */
    private ViewGroup insetFixedFrame = null;

    /**
     * From Android 15 on, apps are drawn edge-to-edge: the content may start under the toolbar and
     * end under the navigation bar, so that e.g. the first row of tiles or the Stop button of the
     * home screen were not reachable. Where the content really is on the screen depends on the
     * device and on the Android version, so measure it after every layout and pad the content
     * view as far as needed.
     */
    private void keepContentInsideSystemBars()
    {
        if (insetFixedFrame != null)
        {
            return;
        }
        View frame = findViewById(android.R.id.content);
        if (!(frame instanceof ViewGroup))
        {
            return;
        }
        insetFixedFrame = (ViewGroup) frame;
        insetFixedFrame.getViewTreeObserver().addOnGlobalLayoutListener(this::padContentInsideSystemBars);
    }

    private void padContentInsideSystemBars()
    {
        if (insetFixedFrame == null || insetFixedFrame.getChildCount() == 0)
        {
            return;
        }
        View content = insetFixedFrame.getChildAt(0);
        // our own padding only, the system must not set it again
        content.setFitsSystemWindows(false);

        int[] position = new int[2];
        content.getLocationOnScreen(position);
        int contentTop = position[1];
        int contentBottom = position[1] + content.getHeight();
        int contentLeft = position[0];
        int contentRight = position[0] + content.getWidth();

        WindowInsetsCompat insets = ViewCompat.getRootWindowInsets(content);
        int barsMask = WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout();
        int insetTop = insets != null ? insets.getInsets(barsMask).top : 0;
        int insetBottom = insets != null ? insets.getInsets(barsMask).bottom : 0;
        // in landscape the navigation bar (and a camera cutout) is at the side
        int insetLeft = insets != null ? insets.getInsets(barsMask).left : 0;
        int insetRight = insets != null ? insets.getInsets(barsMask).right : 0;

        // upper limit: below the toolbar, if it is shown (and not an overlay on purpose)
        boolean overlay = prefs.getBoolean(PREF_AUTOHIDE, false) && prefs.getBoolean(PREF_OVERLAY, false);
        int limitTop = contentTop;
        if (!overlay)
        {
            View toolbar = findViewById(androidx.appcompat.R.id.action_bar_container);
            androidx.appcompat.app.ActionBar actionBar = getSupportActionBar();
            if (toolbar != null && actionBar != null && actionBar.isShowing()
                && toolbar.getVisibility() == View.VISIBLE)
            {
                int[] toolbarPosition = new int[2];
                toolbar.getLocationOnScreen(toolbarPosition);
                limitTop = toolbarPosition[1] + toolbar.getHeight();
            } else
            {
                limitTop = insetTop;
            }
        }

        // lower limit: above the navigation bar
        View decor = getWindow().getDecorView();
        int[] decorPosition = new int[2];
        decor.getLocationOnScreen(decorPosition);
        int limitBottom = decorPosition[1] + decor.getHeight() - insetBottom;

        int limitLeft = decorPosition[0] + insetLeft;
        int limitRight = decorPosition[0] + decor.getWidth() - insetRight;

        int paddingTop = Math.max(0, limitTop - contentTop);
        int paddingBottom = Math.max(0, contentBottom - limitBottom);
        int paddingLeft = Math.max(0, limitLeft - contentLeft);
        int paddingRight = Math.max(0, contentRight - limitRight);
        if (content.getPaddingTop() != paddingTop || content.getPaddingBottom() != paddingBottom
            || content.getPaddingLeft() != paddingLeft || content.getPaddingRight() != paddingRight)
        {
            log.fine("content padding left " + paddingLeft + ", top " + paddingTop
                     + ", right " + paddingRight + ", bottom " + paddingBottom);
            content.setPadding(paddingLeft, paddingTop, paddingRight, paddingBottom);
        }
    }

    /**
     * handle pressing of the BACK-KEY
     */
    @SuppressLint("GestureBackNavigation")
    public void onBackPressed()
    {
        if (getListAdapter() == pluginHandler)
        {
            setObdService(obdService, null);
        } else
        {
            if (CommService.elm.getService() != ObdProt.OBD_SVC_NONE)
            {
                // revert to start view
                setObdService(ObdProt.OBD_SVC_NONE, null);
                // If we return from NON list view (i.e. FILTERED)
                if (dataViewMode != DATA_VIEW_MODE.LIST)
                {
                    // revert to list view
                    setDataViewMode(DATA_VIEW_MODE.LIST);
                    setObdService(ObdProt.OBD_SVC_DATA, null);
                }
            } else
            {
                if (lastBackPressTime < System.currentTimeMillis() - EXIT_TIMEOUT)
                {
                    exitToast =
                            Toast.makeText(this, R.string.back_again_to_exit, Toast.LENGTH_SHORT);
                    exitToast.show();
                    lastBackPressTime = System.currentTimeMillis();
                } else
                {
                    if (exitToast != null)
                    {
                        exitToast.cancel();
                    }
                    super.onBackPressed();
                }
            }
        }
    }

    /**
     * Handler for options menu creation event
     * 
     * Creates the main application menu with organized access to key features:
     * - Connection management (connect/disconnect to OBD adapter)
     * - Data operations (save/load measurement data) 
     * - Settings and configuration
     * - OBD diagnostic services (submenu)
     * 
     * Menu structure is compatible with Android 4.1+ and uses standard
     * Android menu components for maximum maintainability.
     */
    @Override
    public boolean onCreateOptionsMenu(Menu menu)
    {
        // Inflate the main menu with connection, data, and settings options
        getMenuInflater().inflate(R.menu.main, menu);
        // Inflate the OBD services submenu for diagnostic functions
        getMenuInflater().inflate(R.menu.obd_services, menu.findItem(R.id.obd_services).getSubMenu());
        MainActivity.menu = menu;
        // update menu item status for current conversion system
        setConversionSystem(EcuDataItem.cnvSystem);
        
        // Ensure menus are properly visible based on current mode
        updateMenuVisibility();
        
        return true;
    }

    /**
     * Handler for Options menu selection
     * 
     * Handles menu item selections with organized functionality:
     * - Connection Management: Connect/disconnect to OBD adapters
     * - Data Export: Save and load measurement data  
     * - Settings: Access application and OBD configuration
     * - Diagnostics: OBD service functions for vehicle diagnostics
     * 
     * Menu structure provides direct access to key features from any screen.
     * Compatible with Android 4.1+ using standard menu handling.
     */
    @Override
    public boolean onOptionsItemSelected(MenuItem item)
    {
        int id = item.getItemId();
        {
            // Display and UI Management
            if(id == R.id.day_night_mode) {
                // quick toggle: force the opposite of what's currently displayed
                boolean currentlyDark = (getResources().getConfiguration().uiMode
                        & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
                prefs.edit().putString(THEME_MODE, currentlyDark ? "light" : "dark").apply();
                return true;
            }

            // all sensors or only the ones with valid values
            if(id == R.id.show_all_sensors) {
                boolean showAll = !item.isChecked();
                item.setChecked(showAll);
                prefs.edit().putBoolean(ObdItemAdapter.KEY_SHOW_ALL_SENSORS, showAll).apply();
                reloadSensorList();
                return true;
            }

            // Connection Management
            if(id == R.id.secure_connect_scan) {
                setMode(MODE.ONLINE);
                return true;
            }

            if(id == R.id.disconnect) {
                // stop communication service
                if (mCommService != null) {
                    mCommService.stop();
                }
                setMode(MODE.OFFLINE);
                return true;
            }

            // Application Settings and Configuration
            if(id == R.id.reset_preselections) {
                clearPreselections();
                recreate();
                return true;
            }

            if(id == R.id.settings) {
                // Launch settings activity for app configuration
                Intent settingsIntent = new Intent(this, SettingsActivity.class);
                startActivityForResult(settingsIntent, REQUEST_SETTINGS);
                return true;
            }

            if(id == R.id.plugin_manager) {
                setManagerView();
                return true;
            }

            // Data Export and Management
            if(id == R.id.save) {
                // save recorded data (threaded for performance)
                fileHelper.saveDataThreaded();
                return true;
            }

            if(id == R.id.load) {
                setMode(MODE.FILE);
                selectFileToLoad();
                return true;
            }

            // OBD Diagnostic Services
            if(id == R.id.service_none) {
                setObdService(ObdProt.OBD_SVC_NONE, item.getTitle());
                return true;
            }

            if(id == R.id.service_data) {
                setObdService(ObdProt.OBD_SVC_DATA, item.getTitle());
                return true;
            }

            if(id == R.id.service_vid_data) {
                setObdService(ObdProt.OBD_SVC_VEH_INFO, item.getTitle());
                return true;
            }

            if(id == R.id.service_freezeframes) {
                setObdService(ObdProt.OBD_SVC_FREEZEFRAME, item.getTitle());
                return true;
            }

            if(id == R.id.service_testcontrol) {
                setObdService(ObdProt.OBD_SVC_CTRL_MODE, item.getTitle());
                return true;
            }

            if(id == R.id.service_codes) {
                setObdService(ObdProt.OBD_SVC_READ_CODES, item.getTitle());
                return true;
            }

            if(id == R.id.service_clearcodes) {
                clearObdFaultCodes();
                setObdService(ObdProt.OBD_SVC_READ_CODES, item.getTitle());
                return true;
            }
        }

        return super.onOptionsItemSelected(item);
    }

    @Override
    public void onItemCheckedStateChanged(ActionMode mode, int position, long id, boolean checked)
    {
        // Intentionally do nothing
    }

    @Override
    public boolean onCreateActionMode(ActionMode mode, Menu menu)
    {
        MenuInflater inflater = mode.getMenuInflater();
        inflater.inflate(R.menu.context_graph, menu);
        return true;
    }

    @Override
    public boolean onPrepareActionMode(ActionMode mode, Menu menu)
    {
        return false;
    }

    @Override
    public boolean onActionItemClicked(ActionMode mode, MenuItem item)
    {
        int id = item.getItemId();

        if(id == R.id.chart_selected) {
            setDataViewMode(DATA_VIEW_MODE.CHART);
            return true;
        }

        if(id == R.id.hud_selected) {
            setDataViewMode(DATA_VIEW_MODE.HEADUP);
            return true;
        }

        if(id == R.id.dashboard_selected) {
            setDataViewMode(DATA_VIEW_MODE.DASHBOARD);
            return true;
        }

        if(id == R.id.filter_selected) {
            setDataViewMode(DATA_VIEW_MODE.FILTERED);
            return true;
        }

        return false;
    }

    @Override
    public void onDestroyActionMode(ActionMode mode)
    {

    }

    /**
     * Handler for result messages from other activities
     */
    @Override
    public void onActivityResult(int requestCode, int resultCode, Intent data)
    {
        super.onActivityResult(requestCode, resultCode, data);

        boolean secureConnection = false;

        switch (requestCode)
        {
            // device is connected
            case REQUEST_CONNECT_DEVICE_SECURE:
                secureConnection = true;
                // no break here ...
            case REQUEST_CONNECT_DEVICE_INSECURE:
                // When BtDeviceListActivity returns with a device to connect
                if (resultCode == Activity.RESULT_OK)
                {
                    // Get the device MAC address
                    String address = Objects.requireNonNull(data.getExtras()).getString(
                            BtDeviceListActivity.EXTRA_DEVICE_ADDRESS);
                    // save reported address as last setting
                    prefs.edit().putString(PRESELECT.LAST_DEV_ADDRESS.toString(), address).apply();
                    switch(CommService.medium)
                    {
                        case BLE:
                            connectBleDevice(address, secureConnection);
                            break;

                        case BLUETOOTH:
                        default:
                            connectBtDevice(address, secureConnection);
                            break;
                    }
                } else
                {
                    setMode(MODE.OFFLINE);
                }
                break;

            // USB device selected
            case REQUEST_CONNECT_DEVICE_USB:
                // DeviceListActivity returns with a device to connect
                if (resultCode == Activity.RESULT_OK)
                {
                    mCommService = new UsbCommService(this, mHandler);
                    mCommService.connect(UsbDeviceListActivity.selectedPort, true);
                } else
                {
                    setMode(MODE.OFFLINE);
                }
                break;

            // bluetooth enabled
            case REQUEST_ENABLE_BT:
                // When the request to enable Bluetooth returns
                if (resultCode == Activity.RESULT_OK)
                {
                    // Start online mode
                    setMode(MODE.ONLINE);
                } else
                {
                    // Set offline mode
                    setMode(MODE.OFFLINE);
                }
                break;

            // file selected
            case REQUEST_SELECT_FILE:
                if (resultCode == RESULT_OK)
                {
                    // Get the Uri of the selected file
                    Uri uri = data.getData();
                    loadDataFromUri(uri);
                }
                break;

            // settings finished
            case REQUEST_SETTINGS:
            {
                // change handling done by callbacks
            }
            break;

            // graphical data view finished
            case REQUEST_GRAPH_DISPLAY_DONE:
                // let context know that we are in list mode again ...
                dataViewMode = DATA_VIEW_MODE.LIST;
                break;
        }
    }

    void loadDataFromUri(Uri uri) {
        log.info("Load content: " + uri);
        // load data ...
        fileHelper.loadDataThreaded(uri, mHandler);
        // don't allow saving it again
        setMenuItemEnable(R.id.save, false);
        setMenuItemEnable(R.id.obd_services, true);
    }

    @Override
    public void onSharedPreferenceChanged(SharedPreferences prefs, String key)
    {
        // keep main display on?
        if (key == null || KEEP_SCREEN_ON.equals(key))
        {
            getWindow().addFlags(prefs.getBoolean(KEEP_SCREEN_ON, false)
                    ? WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
                    : 0);
        }

        // FULL SCREEN operation based on preference settings
        if (key == null || PREF_FULLSCREEN.equals(key))
        {
            getWindow().setFlags(prefs.getBoolean(PREF_FULLSCREEN, true)
                            ? WindowManager.LayoutParams.FLAG_FULLSCREEN : 0,
                    WindowManager.LayoutParams.FLAG_FULLSCREEN);
        }

        // theme (day/night) mode
        if (key == null || THEME_MODE.equals(key))
        {
            applyThemeMode(true);
        }

        // vehicle of the main panel
        if (key != null && VehicleProfile.KEY_PROFILE.equals(key))
        {
            applyVehicleProfile();
            if (panel != null)
            {
                showHomeScreen();
            }
        }

        // set default comm medium
        if (key == null || SettingsActivity.KEY_COMM_MEDIUM.equals(key))
        {
            CommService.medium =
                    CommService.MEDIUM.values()[
                            getPrefsInt(SettingsActivity.KEY_COMM_MEDIUM,
                                    CommService.MEDIUM.BLUETOOTH.ordinal())];
        }

        // enable/disable ELM adaptive timing
        if (key == null || ELM_ADAPTIVE_TIMING.equals(key))
        {
            CommService.elm.mAdaptiveTiming.setMode(
                    ElmProt.AdaptTimingMode.valueOf(
                            prefs.getString(ELM_ADAPTIVE_TIMING,
                                    ElmProt.AdaptTimingMode.OFF.toString())));
        }

        // set protocol flag to initiate immediate reset on NRC reception
        if (key == null || ELM_RESET_ON_NRC.equals(key))
        {
            CommService.elm.setResetOnNrc(prefs.getBoolean(ELM_RESET_ON_NRC, false));
        }

        // set custom ELM init commands
        if (key == null || ELM_CUSTOM_INIT_CMDS.equals(key))
        {
            String value = prefs.getString(ELM_CUSTOM_INIT_CMDS, null);
            if (value != null && value.length() > 0)
            {
                CommService.elm.setCustomInitCommands(value.split("\n"));
            }
        }

        // ELM timeout
        if (key == null || SettingsActivity.ELM_MIN_TIMEOUT.equals(key))
        {
            CommService.elm.mAdaptiveTiming.setElmTimeoutMin(
                    getPrefsInt(SettingsActivity.ELM_MIN_TIMEOUT,
                            CommService.elm.mAdaptiveTiming.getElmTimeoutMin()));
        }

        // ... measurement system
        if (key == null || MEASURE_SYSTEM.equals(key))
        {
            setConversionSystem(getPrefsInt(MEASURE_SYSTEM, EcuDataItem.SYSTEM_METRIC));
        }

        // ... preferred protocol
        if (key == null || SettingsActivity.KEY_PROT_SELECT.equals(key))
        {
            ElmProt.setPreferredProtocol(getPrefsInt(SettingsActivity.KEY_PROT_SELECT, 0));
        }

        // log levels
        if (key == null || LOG_MASTER.equals(key))
        {
            setLogLevels();
        }

        // update from protocol extensions
        if (key == null || key.startsWith("ext_file-"))
        {
            loadPreferredExtensions();
        }

        // set disabled ELM commands
        if (key == null || SettingsActivity.ELM_CMD_DISABLE.equals(key))
        {
            ElmProt.disableCommands(prefs.getStringSet(SettingsActivity.ELM_CMD_DISABLE, null));
        }

        // AutoHide ToolBar
        if (key == null || PREF_AUTOHIDE.equals(key) || PREF_AUTOHIDE_DELAY.equals(key))
        {
            setAutoHider(prefs.getBoolean(PREF_AUTOHIDE, false));
        }

        // Max. data disabling debounce counter
        if (key == null || PREF_DATA_DISABLE_MAX.equals(key))
        {
            EcuDataItem.MAX_ERROR_COUNT = getPrefsInt(PREF_DATA_DISABLE_MAX, 3);
        }

        // Customized PID display color preference
        if (key != null)
        {
            // specific key -> update single
            updatePidColor(key);
            updatePidDisplayRange(key);
            updatePidUpdatePeriod(key);
        }
        else
        {
            // loop through all keys
            for (String currKey : prefs.getAll().keySet())
            {
                // update by key
                updatePidColor(currKey);
                updatePidDisplayRange(currKey);
                updatePidUpdatePeriod(currKey);
            }
        }
    }

    /**
     * Update PID PV display color from preference
     * @param key Preference key
     */
    private void updatePidColor(String key)
    {
        int pos = key.indexOf("/".concat(EcuDataPv.FID_COLOR));
        if(pos >= 0)
        {
            String mnemonic = key.substring(0, pos);
            EcuDataItem itm = EcuDataItems.byMnemonic.get(mnemonic);
            // Default BLACK is to detect key removal
            Integer color = prefs.getInt(key, Color.BLACK);
            if(Color.BLACK != color)
            {
                itm.pv.put(EcuDataPv.FID_COLOR, color);
                log.info(String.format("PID pref %s=#%08x", key, color));
            }
        }
    }

    /**
     * Update PID PV display color from preference
     * @param key Preference key
     */
    private void updatePidDisplayRange(String key)
    {
        final String[] rangeFields = new String[]
        {
            EcuDataPv.FID_MIN,
            EcuDataPv.FID_MAX
        };
        // Loop through <MIN/MAX>> fields
        for (String field : rangeFields)
        {
            // If preference key matches PID/<MIN/MAX>
            int pos = key.indexOf("/".concat(field));
            if (pos >= 0)
            {
                // Default MAX_VALUE is to detect key removal
                Number value = prefs.getFloat(key, Float.MAX_VALUE);
                if (Float.MAX_VALUE != value.floatValue())
                {
                    // Find corresponding data item
                    String mnemonic = key.substring(0, pos);
                    EcuDataItem itm = EcuDataItems.byMnemonic.get(mnemonic);
                    // update display range limit in data item
                    itm.pv.put(field, value);

                    log.info(String.format("PID pref %s=%f", key, value));
                }
            }
        }
    }

    /**
     * Update customized PID display update period from preference
     * @param key Preference key
     */
    private void updatePidUpdatePeriod(String key)
    {
            // If preference key matches PID/<MIN/MAX>
            int pos = key.indexOf("/".concat(EcuDataPv.FID_UPDT_PERIOD));
            if (pos >= 0)
            {
                // Default MAX_VALUE is to detect key removal
                long value = prefs.getLong(key, 0);
                if (0 != value)
                {
                    // Find corresponding data item
                    String mnemonic = key.substring(0, pos);
                    EcuDataItem itm = EcuDataItems.byMnemonic.get(mnemonic);
                    // update display range limit in data item
                    itm.updatePeriod_ms = value;

                    log.info(String.format("PID pref %s=%d", key, value));
                }
            }
    }

    /**
     * Handle long licks on OBD data list items
     */
    @Override
    public boolean onItemLongClick(AdapterView<?> parent, View view, int position, long id)
    {
        Intent intent;
        EcuDataPv pv;

        switch (CommService.elm.getService())
        {
            /* if we are in OBD data mode:
             * ->Long click on an item starts the single item dashboard activity
             */
            case ObdProt.OBD_SVC_DATA:
                pv = (EcuDataPv) getListAdapter().getItem(position);
                /* only numeric values may be shown as graph/dashboard */
                if (pv.get(EcuDataPv.FID_VALUE) instanceof Number)
                {
                    DashBoardActivity.setAdapter(getListAdapter());
                    intent = new Intent(this, DashBoardActivity.class);
                    intent.putExtra(DashBoardActivity.POSITIONS, new int[]{position});
                    startActivity(intent);
                }
                break;

            /* If we are in DFC mode of any kind
             * -> Long click leads to a web search for selected DFC
             */
            case ObdProt.OBD_SVC_READ_CODES:
            case ObdProt.OBD_SVC_PERMACODES:
            case ObdProt.OBD_SVC_PENDINGCODES:
                try
                {
                    intent = new Intent(Intent.ACTION_WEB_SEARCH);
                    EcuCodeItem dfc = (EcuCodeItem) getListAdapter().getItem(position);
                    intent.putExtra(SearchManager.QUERY,
                            "OBD " + String.valueOf(dfc.get(EcuCodeItem.FID_CODE)));
                    startActivity(intent);
                } catch (Exception e)
                {
                    log.log(Level.SEVERE, "WebSearch DFC", e);
                    Toast.makeText(this, e.getMessage(), Toast.LENGTH_LONG).show();
                }
                break;

            case ObdProt.OBD_SVC_VEH_INFO:
                // copy VID content to clipboard ...
                pv = (EcuDataPv) getListAdapter().getItem(position);
                ClipboardManager clipboard = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                ClipData clip = ClipData.newPlainText(String.valueOf(pv.get(EcuDataPv.FID_DESCRIPT)),
                        String.valueOf(pv.get(EcuDataPv.FID_VALUE)));
                clipboard.setPrimaryClip(clip);
                // Show Toast message
                Toast.makeText(this, R.string.copied_to_clipboard, Toast.LENGTH_SHORT).show();
                break;

            case ObdProt.OBD_SVC_CTRL_MODE:
                pv = (EcuDataPv) getListAdapter().getItem(position);
                // Confirm & perform OBD test control ...
                confirmObdTestControl(pv.get(EcuDataPv.FID_DESCRIPT).toString(),
                        ObdProt.OBD_SVC_CTRL_MODE,
                        pv.getAsInt(EcuDataPv.FID_PID));
                break;
        }
        return true;
    }

    /**
     * Handler for PV change events This handler just forwards the PV change
     * events to the android handler, since all adapter / GUI actions have to be
     * performed from the main handler
     *
     * @param event PvChangeEvent which is reported
     */
    @Override
    public synchronized void pvChanged(PvChangeEvent event)
    {
        // forward PV change to the UI Activity
        Message msg = mHandler.obtainMessage(MainActivity.MESSAGE_DATA_ITEMS_CHANGED);
        if (!event.isChildEvent())
        {
            msg.obj = event;
            mHandler.sendMessage(msg);
        }
    }

    /**
     * Check if restore of specified preselection is wanted from settings
     *
     * @param preselect specified preselect
     * @return flag if preselection shall be restored
     */
    private boolean istRestoreWanted(PRESELECT preselect)
    {
        // reconnect after a rebuild: same adapter, same ECU, no questions
        if (resumingConnection
            && (preselect == PRESELECT.LAST_DEV_ADDRESS || preselect == PRESELECT.LAST_ECU_ADDRESS))
        {
            return true;
        }
        return prefs.getStringSet(PREF_USE_LAST, emptyStringSet).contains(preselect.toString());
    }

    /**
     * Check if last data selection shall be restored
     * <p>
     * If previously selected items shall be re-selected, then re-select them
     */
    private void checkToRestoreLastDataSelection()
    {
        // if last data items shall be restored
        if (istRestoreWanted(PRESELECT.LAST_ITEMS))
        {
            // get preference for last seleted items
            int[] lastSelectedItems =
                    toIntArray(prefs.getString(PRESELECT.LAST_ITEMS.toString(), ""));
            // select last selected items
            if (lastSelectedItems.length > 0)
            {
                if (!selectDataItems(lastSelectedItems))
                {
                    // if items could not be applied
                    // remove invalid preselection
                    prefs.edit().remove(PRESELECT.LAST_ITEMS.toString()).apply();
                    log.warning(String.format("Invalid preselection: %s",
                            Arrays.toString(lastSelectedItems)));
                }
            }
        }
    }

    /**
     * Check if last view mode shall be restored
     * <p>
     * If last view mode shall be restored by user settings,
     * then restore the last selected view mode
     */
    private void checkToRestoreLastViewMode()
    {
        // if last view mode shall be restored
        if (istRestoreWanted(PRESELECT.LAST_VIEW_MODE))
        {
            // set last data view mode
            DATA_VIEW_MODE lastMode =
                    DATA_VIEW_MODE.valueOf(prefs.getString(PRESELECT.LAST_VIEW_MODE.toString(),
                            DATA_VIEW_MODE.LIST.toString()));
            setDataViewMode(lastMode);
        }
    }

    /**
     * convert result of Arrays.toString(int[]) back into int[]
     *
     * @param input String of array
     * @return int[] of String value
     */
    private int[] toIntArray(String input)
    {
        int[] result = {};
        int numValidEntries = 0;
        try
        {
            String beforeSplit = input.replaceAll("\\[|]|\\s", "");
            String[] split = beforeSplit.split(",");
            int[] ints = new int[split.length];
            for (String s : split)
            {
                if (s.length() > 0)
                {
                    ints[numValidEntries++] = Integer.parseInt(s);
                }
            }
            result = Arrays.copyOf(ints, numValidEntries);
        } catch (Exception ex)
        {
            log.severe(ex.toString());
        }

        return result;
    }

    /**
     * Return a human-readable protocol description for well-known ECU addresses,
     * or an empty string if the address is not recognised.
     */
    private static String describeEcuAddress(int addr)
    {
        switch (addr)
        {
            case 0x7E8:      return "ECM (11-bit CAN)";
            case 0x7E9:      return "TCM (11-bit CAN)";
            case 0x7EA:      return "SCM (11-bit CAN)";
            case 0x18DAF110: return "ECM (29-bit CAN)";
            case 0x18DAF121: return "TCM (29-bit CAN)";
            // Honda Civic, as reported by the owner (not verified against a vehicle documentation)
            case 0x18DAF111: return "ECM (Honda, 29-bit CAN)";
            case 0x18DAF11D: return "TCM (Honda, 29-bit CAN)";
            case 0x10:       return "ECM (KW2000/ISO9141)";
            case 0x12:       return "TCM (KW2000/ISO9141)";
            default:         return "";
        }
    }

    /**
     * Prompt for selection of a single ECU from list of available ECUs
     *
     * @param ecuAdresses List of available ECUs
     */
    private void selectEcu(final Set<Integer> ecuAdresses)
    {
        // if more than one ECUs available ...
        if (ecuAdresses.size() > 1)
        {
            int preferredAddress = prefs.getInt(PRESELECT.LAST_ECU_ADDRESS.toString(), 0);
            // check if last preferred address matches any of the reported addresses
            if (istRestoreWanted(PRESELECT.LAST_ECU_ADDRESS)
                    && ecuAdresses.contains(preferredAddress))
            {
                // set address
                CommService.elm.setEcuAddress(preferredAddress);
            } else
            {
                // NO match with preference -> allow selection

                // .. allow selection of single ECU address ...
                final Integer[] addrArray = ecuAdresses.toArray(new Integer[0]);
                final CharSequence[] entries = new CharSequence[addrArray.length];
                for (int i = 0; i < addrArray.length; i++)
                {
                    String desc = describeEcuAddress(addrArray[i]);
                    entries[i] = desc.isEmpty()
                            ? String.format("0x%X", addrArray[i])
                            : String.format("0x%X — %s", addrArray[i], desc);
                }
                // show dialog ...
                dlgBuilder
                        .setTitle(R.string.select_ecu_addr)
                        .setItems(entries, new DialogInterface.OnClickListener()
                        {
                            @Override
                            public void onClick(DialogInterface dialog, int which)
                            {
                                int address = addrArray[which];
                                // set address
                                CommService.elm.setEcuAddress(address);
                                // set this as preference (preference change will trigger ELM command)
                                prefs.edit().putInt(PRESELECT.LAST_ECU_ADDRESS.toString(), address)
                                        .apply();
                            }
                        })
                        .show();
            }
        }
    }

    /**
     * OnClick handler - Browse URL from content description
     *
     * @param view view source of click event
     */
    public void browseClickedUrl(View view)
    {
        String url = view.getContentDescription().toString();
        startActivity(new Intent(Intent.ACTION_VIEW).setData(Uri.parse(url)));
    }

    /**
     * Unhide action bar
     */
    private void unHideActionBar()
    {
        if (toolbarAutoHider != null)
        {
            toolbarAutoHider.showComponent();
        }
    }

    /**
     * Read the tri-state theme preference, migrating the old boolean night_mode
     * preference on first read for users upgrading from an earlier version.
     */
    static String getThemeModePref(SharedPreferences prefs)
    {
        if (prefs.contains(THEME_MODE))
        {
            return prefs.getString(THEME_MODE, "system");
        }
        if (prefs.contains(NIGHT_MODE))
        {
            String migrated = prefs.getBoolean(NIGHT_MODE, false) ? "dark" : "light";
            prefs.edit().putString(THEME_MODE, migrated).remove(NIGHT_MODE).apply();
            return migrated;
        }
        return "system";
    }

    static int themeModeToNightMode(String themeMode)
    {
        switch (themeMode)
        {
            case "dark":
                return AppCompatDelegate.MODE_NIGHT_YES;
            case "light":
                return AppCompatDelegate.MODE_NIGHT_NO;
            default:
                return AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM;
        }
    }

    /** set once the adapter type was checked for the wrong default (see repairAdapterTypeDefault) */
    static final String PREF_MEDIUM_DEFAULT_REPAIRED = "comm_medium_default_repaired";

    /**
     * The settings had the adapter type DEMO ("0") as default value. Opening the settings saved it,
     * and from then on "Start" ran the demo instead of connecting to the Bluetooth adapter. Once,
     * replace a saved DEMO by Bluetooth: the demo is started with its own button.
     */
    static void repairAdapterTypeDefault(SharedPreferences prefs)
    {
        if (prefs.getBoolean(PREF_MEDIUM_DEFAULT_REPAIRED, false))
        {
            return;
        }
        SharedPreferences.Editor edit = prefs.edit();
        if (String.valueOf(CommService.MEDIUM.DEMO.ordinal())
                  .equals(prefs.getString(SettingsActivity.KEY_COMM_MEDIUM, null)))
        {
            edit.putString(SettingsActivity.KEY_COMM_MEDIUM,
                           String.valueOf(CommService.MEDIUM.BLUETOOTH.ordinal()));
        }
        edit.putBoolean(PREF_MEDIUM_DEFAULT_REPAIRED, true).apply();
    }

    /**
     * Apply the tri-state theme preference application-wide via AppCompatDelegate.
     * PluginManager (MainActivity's superclass) migrated to AppCompatActivity in
     * AndrOBD-libplugin#36, so AppCompatDelegate's override reaches MainActivity
     * correctly like any other activity here; this explicit recreate() is just a
     * belt-and-braces trigger for a live preference change, not a workaround for
     * a missing AppCompatActivity base.
     */
    private void applyThemeMode(boolean recreateIfChanged)
    {
        int wanted = themeModeToNightMode(getThemeModePref(prefs));
        boolean changed = AppCompatDelegate.getDefaultNightMode() != wanted;
        AppCompatDelegate.setDefaultNightMode(wanted);
        if (changed && recreateIfChanged)
        {
            recreate();
        }
    }

    private void setNumCodes(int newNumCodes)
    {
        // set list background based on MIL status
        View list = findViewById(R.id.obd_list);
        if (list != null)
        {
            list.setBackgroundResource((newNumCodes & 0x80) != 0
                    ? R.drawable.mil_on
                    : R.drawable.mil_off);
        }
        // enable / disable freeze frames based on number of codes
        setMenuItemEnable(R.id.service_freezeframes, (newNumCodes != 0));
    }

    /**
     * Set enabled state for a specified menu item
     * This includes visual feedback by shading disabled items to clearly
     * indicate their state to users.
     * 
     * Used to dynamically enable/disable menu options based on:
     * - Connection status (enable diagnostic functions when connected)
     * - Data availability (enable freeze frames when fault codes exist)
     * - Application state (enable disconnect when connected)
     *
     * @param id      ID of menu item to modify
     * @param enabled flag if item should be enabled/disabled
     */
    private void setMenuItemEnable(int id, boolean enabled)
    {
        if (menu != null)
        {
            MenuItem item = menu.findItem(id);
            if (item != null)
            {
                item.setEnabled(enabled);

                // if menu item has icon, adjust its visual appearance
                Drawable icon = item.getIcon();
                if (icon != null)
                {
                    // set icon transparency to provide visual feedback
                    icon.setAlpha(enabled ? 255 : 127);
                }
            }
        }
    }

    /**
     * Set visibility state for a specified menu item
     * Used to show/hide menu items based on application context.
     * 
     * Examples:
     * - Show "Connect" when disconnected, hide when connected
     * - Show "Disconnect" when connected, hide when disconnected  
     * - Show diagnostic options only when adapter is connected
     *
     * @param id      ID of menu item to modify
     * @param visible flag if item should be visible/hidden
     */
    private void setMenuItemVisible(int id, boolean visible)
    {
        if (menu != null)
        {
            MenuItem item = menu.findItem(id);
            if (item != null)
            {
                item.setVisible(visible);
            }
        }
    }

    /**
     * Update menu visibility based on current mode
     */
    private void updateMenuVisibility()
    {
        if (menu == null) return;
        updateSensorMenu();
        
        switch (mode)
        {
            case OFFLINE:
                // In offline mode, show connect button, hide disconnect
                setMenuItemVisible(R.id.secure_connect_scan, true);
                setMenuItemVisible(R.id.disconnect, false);
                setMenuItemEnable(R.id.obd_services, false);
                // Ensure other important menu items are visible
                setMenuItemVisible(R.id.settings, true);
                setMenuItemVisible(R.id.day_night_mode, true);
                break;

            case DEMO:
            case ONLINE:
                // In online mode, hide connect button, show disconnect
                setMenuItemVisible(R.id.secure_connect_scan, false);
                setMenuItemVisible(R.id.disconnect, true);
                setMenuItemEnable(R.id.obd_services, true);
                break;
                
            default:
                // Default visibility for other modes
                break;
        }
    }

    /**
     * Menu entry "Show all sensors": only in the list of the live data, checked as saved
     */
    private void updateSensorMenu()
    {
        if (menu == null) return;
        MenuItem sensors = menu.findItem(R.id.show_all_sensors);
        if (sensors != null)
        {
            sensors.setVisible(obdService == ObdProt.OBD_SVC_DATA);
            sensors.setChecked(prefs.getBoolean(ObdItemAdapter.KEY_SHOW_ALL_SENSORS, false));
        }
    }

    /** the hint for an empty sensor list was shown already (once for every opening of the list) */
    private boolean sensorHintShown = false;
    /** time when the list of the live data was opened */
    private long sensorListOpened_ms = 0;
    /** the vehicle needs some time to answer: only after this time an empty list gets a hint */
    private static final long SENSOR_HINT_DELAY_MS = 10_000;

    /**
     * Sensors which got their first valid value appear in the list, sensors which lost it go.
     * Called regularly while the list of the live data is shown.
     */
    /** time of the last check of the sensor list */
    private long sensorListChecked_ms = 0;
    /** the sensor list is checked at most this often */
    private static final long SENSOR_LIST_CHECK_MS = 1000;

    private void refreshSensorList()
    {
        if (currDataAdapter != mPidAdapter || obdService != ObdProt.OBD_SVC_DATA)
        {
            return;
        }
        long now = System.currentTimeMillis();
        if (now - sensorListChecked_ms < SENSOR_LIST_CHECK_MS)
        {
            return;
        }
        sensorListChecked_ms = now;
        // do not change the list while the user selects sensors
        if (getListView().getCheckedItemCount() > 0)
        {
            return;
        }
        if (mPidAdapter.refreshShownSensors())
        {
            // append plugin measurements to data list
            mPidAdapter.addAll(mPluginPvs.values());
        }
        // an empty list looks like a defect: tell why it is empty
        if (!sensorHintShown && mPidAdapter.isEmptyList() && mPidAdapter.isValidOnlyMode()
            && getMode() != MODE.OFFLINE
            && System.currentTimeMillis() - sensorListOpened_ms > SENSOR_HINT_DELAY_MS)
        {
            sensorHintShown = true;
            Toast.makeText(this, R.string.sensors_waiting, Toast.LENGTH_LONG).show();
        }
    }

    /**
     * Build the list of the live data again (after "Show all sensors" was changed)
     */
    private void reloadSensorList()
    {
        if (currDataAdapter == mPidAdapter && obdService == ObdProt.OBD_SVC_DATA)
        {
            mPidAdapter.setPvList(ObdProt.PidPvs);
            // append plugin measurements to data list
            mPidAdapter.addAll(mPluginPvs.values());
        }
    }

    /**
     * start/stop the autmatic toolbar hider
     */
    private void setAutoHider(boolean active)
    {
        // disable existing hider
        if (toolbarAutoHider != null)
        {
            // cancel auto hider
            toolbarAutoHider.cancel();
            // forget about it
            toolbarAutoHider = null;
        }

        // if new hider shall be activated
        if (active)
        {
            int timeout = getPrefsInt(MainActivity.PREF_AUTOHIDE_DELAY, 15);
            toolbarAutoHider = new AutoHider(this,
                    mHandler,
                    timeout * 1000);
            // start with update resolution of 1 second
            toolbarAutoHider.start(1000);
        }
    }

    /**
     * Get preference int value
     *
     * @param key          preference key name
     * @param defaultValue numeric default value
     * @return preference int value
     */
    @SuppressLint("DefaultLocale")
    private int getPrefsInt(String key, int defaultValue)
    {
        int result = defaultValue;

        try
        {
            result = Integer.valueOf(prefs.getString(key, String.valueOf(defaultValue)));
        } catch (Exception ex)
        {
            // log error message
            log.severe(String.format("Preference '%s'(%d): %s", key, result, ex.toString()));
        }

        return result;
    }

    /**
     * set listeners for data structure changes
     */
    private void setDataListeners()
    {
        // add pv change listeners to trigger model updates
        ObdProt.PidPvs.addPvChangeListener(this,
                PvChangeEvent.PV_ADDED
                        | PvChangeEvent.PV_CLEARED
        );
        ObdProt.VidPvs.addPvChangeListener(this,
                PvChangeEvent.PV_ADDED
                        | PvChangeEvent.PV_CLEARED
        );
        ObdProt.tCodes.addPvChangeListener(this,
                PvChangeEvent.PV_ADDED
                        | PvChangeEvent.PV_CLEARED
        );
        mPluginPvs.addPvChangeListener(this,
                PvChangeEvent.PV_ADDED
                        | PvChangeEvent.PV_CLEARED
        );
        ObdProt.MisfirePvs.addPvChangeListener(this,
                PvChangeEvent.PV_ADDED
                        | PvChangeEvent.PV_CLEARED
        );
    }

    /**
     * set listeners for data structure changes
     */
    private void removeDataListeners()
    {
        // remove pv change listeners
        ObdProt.PidPvs.removePvChangeListener(this);
        ObdProt.VidPvs.removePvChangeListener(this);
        ObdProt.tCodes.removePvChangeListener(this);
        mPluginPvs.removePvChangeListener(this);
        ObdProt.MisfirePvs.removePvChangeListener(this);
    }

    /**
     * get current operating mode
     */
    private MODE getMode()
    {
        return mode;
    }

    /**
     * set new operating mode
     *
     * @param mode new mode
     */
    private void setMode(MODE mode)
    {
        // if this is a mode change, or file reload ...
        if (mode != this.mode || mode == MODE.FILE)
        {
            if (mode != MODE.DEMO)
            {
                stopDemoService();
            }

            // Disable data updates in FILE mode
            ObdItemAdapter.allowDataUpdates = (mode != MODE.FILE);

            switch (mode)
            {
                case OFFLINE:
                    // Mode handled by updateMenuVisibility()
                    break;

                case ONLINE:
                    switch (CommService.medium)
                    {
                        case DEMO:
                            startDemoService();
                            break;

                        case BLUETOOTH:
                            if (askBluetoothPermissionToStart())
                            {
                                mode = MODE.OFFLINE;
                            } else if (mBluetoothAdapter == null || !mBluetoothAdapter.isEnabled())
                            {
                                Toast.makeText(this, getString(R.string.none_found), Toast.LENGTH_SHORT).show();
                                mode = MODE.OFFLINE;
                            } else
                            {
                                // if pre-settings shall be used ...
                                String address = prefs.getString(PRESELECT.LAST_DEV_ADDRESS.toString(), null);
                                if (istRestoreWanted(PRESELECT.LAST_DEV_ADDRESS)
                                        && address != null)
                                {
                                    // ... connect with previously connected device
                                    connectBtDevice(address, prefs.getBoolean("bt_secure_connection", false));
                                } else
                                {
                                    // ... otherwise launch the BtDeviceListActivity to see devices and do scan
                                    Intent serverIntent = new Intent(this, BtDeviceListActivity.class);
                                    startActivityForResult(serverIntent,
                                            prefs.getBoolean("bt_secure_connection", false)
                                                    ? REQUEST_CONNECT_DEVICE_SECURE
                                                    : REQUEST_CONNECT_DEVICE_INSECURE);
                                }
                            }
                            break;

                        case BLE:
                            if (askBluetoothPermissionToStart())
                            {
                                mode = MODE.OFFLINE;
                            } else if (mBluetoothAdapter == null || !mBluetoothAdapter.isEnabled())
                            {
                                Toast.makeText(this, getString(R.string.none_found), Toast.LENGTH_SHORT).show();
                                mode = MODE.OFFLINE;
                            } else
                            {
                                // if pre-settings shall be used ...
                                String address = prefs.getString(PRESELECT.LAST_DEV_ADDRESS.toString(), null);
                                if (istRestoreWanted(PRESELECT.LAST_DEV_ADDRESS)
                                        && address != null)
                                {
                                    // ... connect with previously connected device
                                    connectBleDevice(address, prefs.getBoolean("bt_secure_connection", false));
                                } else
                                {
                                    // ... otherwise launch the BtDeviceListActivity to see devices and do scan
                                    Intent serverIntent = new Intent(this, BleDeviceListActivity.class);
                                    startActivityForResult(serverIntent,
                                            prefs.getBoolean("bt_secure_connection", false)
                                                    ? REQUEST_CONNECT_DEVICE_SECURE
                                                    : REQUEST_CONNECT_DEVICE_INSECURE);
                                }
                            }
                            break;

                        case USB:
                            Intent enableIntent = new Intent(this, UsbDeviceListActivity.class);
                            startActivityForResult(enableIntent, REQUEST_CONNECT_DEVICE_USB);
                            break;

                        case NETWORK:
                            connectNetworkDevice(prefs.getString(DEVICE_ADDRESS, null),
                                    getPrefsInt(DEVICE_PORT, 23));
                            break;
                    }
                    break;

                case DEMO:
                    startDemoService();
                    break;

                case FILE:
                    setStatus(R.string.saved_data);
                    break;

            }
            // remember previous mode
            // set new mode
            this.mode = mode;
            setStatus(mode.toString());

            // Update menu visibility after mode change
            updateMenuVisibility();
            updateHomePanel();
        }
    }

    /**
     * set mesaurement conversion system to metric/imperial
     *
     * @param cnvId ID for metric/imperial conversion
     */
    private void setConversionSystem(int cnvId)
    {
        log.info("Conversion: " + getResources().getStringArray(R.array.measure_options)[cnvId]);
        if (EcuDataItem.cnvSystem != cnvId)
        {
            // set coversion system
            EcuDataItem.cnvSystem = cnvId;
        }
    }

    /**
     * Set up loggers
     */
    private void setupLoggers()
    {
        // Apply level first; if logging is OFF, skip creating the log directory and file.
        setLogLevels();
        if (Level.OFF.equals(rootLogger.getLevel())) return;

        // set file handler for log file output
        String logFileName = FileHelper.getPath(this).concat(File.separator).concat("log");
        try
        {
            // ensure log directory is available
            //noinspection ResultOfMethodCallIgnored
            new File(logFileName).mkdirs();
            // Create new log file handler (max. 250 MB, 5 files rotated, non appending)
            logFileHandler = new FileHandler(logFileName.concat("/AndrOBD.log.%g.txt"),
                    250 * 1024 * 1024,
                    5,
                    false);
            // Set log message formatter
            logFileHandler.setFormatter(new SimpleFormatter()
            {
                final String format = "%1$tF\t%1$tT.%1$tL\t%4$s\t%3$s\t%5$s%n";

                @SuppressLint("DefaultLocale")
                @Override
                public synchronized String format(LogRecord lr)
                {
                    return String.format(format,
                            new Date(lr.getMillis()),
                            lr.getSourceClassName(),
                            lr.getLoggerName(),
                            lr.getLevel().getName(),
                            lr.getMessage()
                    );
                }
            });
            // add file logging ...
            rootLogger.addHandler(logFileHandler);
        } catch (IOException e)
        {
            // try to log error (at least with system logging)
            log.log(Level.SEVERE, logFileName, e);
        }
    }

    /**
     * Set logging levels from shared preferences
     */
    private void setLogLevels()
    {
        // get level from preferences
        Level level;
        try
        {
            level = Level.parse(prefs.getString(LOG_MASTER, "INFO"));
        } catch (Exception e)
        {
            level = Level.INFO;
        }

        // set logger main level
        MainActivity.rootLogger.setLevel(level);
    }

    /**
     * Load optional extension files which may have
     * been defined in preferences.
     * I/O is performed on a background thread to avoid blocking the main thread.
     */
    private void loadPreferredExtensions()
    {
        final String convFilePath = prefs.getString(SettingsActivity.extKeys[0], null);
        final String pidFilePath  = prefs.getString(SettingsActivity.extKeys[1], null);

        executor.execute(new Runnable()
        {
            @Override
            public void run()
            {
                final StringBuilder errors = new StringBuilder();

                // custom conversions
                if (convFilePath != null)
                {
                    try (InputStream inStr = getContentResolver().openInputStream(Uri.parse(convFilePath)))
                    {
                        if (inStr != null)
                        {
                            log.info("Load ext. conversions: " + convFilePath);
                            EcuDataItems.cnv.loadFromStream(inStr);
                        }
                    } catch (Exception e)
                    {
                        log.log(Level.SEVERE, "Load ext. conversions: ", e);
                        e.printStackTrace();
                        errors.append(e.getLocalizedMessage()).append("\n");
                    }
                }

                // custom PIDs
                if (pidFilePath != null)
                {
                    try (InputStream inStr = getContentResolver().openInputStream(Uri.parse(pidFilePath)))
                    {
                        if (inStr != null)
                        {
                            log.info("Load ext. PIDs: " + pidFilePath);
                            ObdProt.dataItems.loadFromStream(inStr);
                        }
                    } catch (Exception e)
                    {
                        log.log(Level.SEVERE, "Load ext. PIDs: ", e);
                        e.printStackTrace();
                        errors.append(e.getLocalizedMessage()).append("\n");
                    }
                }

                // show any errors on the main thread
                if (errors.length() != 0)
                {
                    mHandler.post(new Runnable()
                    {
                        @Override
                        public void run()
                        {
                            if (!isFinishing() && !isDestroyed())
                            {
                                dlgBuilder
                                        .setIcon(android.R.drawable.ic_dialog_alert)
                                        .setTitle(R.string.extension_loading)
                                        .setMessage(getString(R.string.check_cust_settings) + errors)
                                        .show();
                            }
                        }
                    });
                }
            }
        });
    }

    /**
     * Stop demo mode Thread
     */
    private void stopDemoService()
    {
        if (getMode() == MODE.DEMO)
        {
            ElmProt.runDemo = false;
            if (!isChangingConfigurations())
            {
                Toast.makeText(this, getString(R.string.demo_stopped), Toast.LENGTH_SHORT).show();
            }
        }
    }

    /**
     * Start demo mode Thread
     */
    private void startDemoService()
    {
        if (getMode() != MODE.DEMO)
        {
            mode = MODE.DEMO;
            setStatus(getString(R.string.demo));
            Toast.makeText(this, getString(R.string.demo_started), Toast.LENGTH_SHORT).show();

            boolean allowConnect = mBluetoothAdapter != null && mBluetoothAdapter.isEnabled();
            setMenuItemVisible(R.id.secure_connect_scan, allowConnect);
            setMenuItemVisible(R.id.disconnect, !allowConnect);

            setMenuItemEnable(R.id.obd_services, true);
            // the demo of the previous activity (rebuild) must have ended: only one may run
            if (demoThread != null && demoThread.isAlive())
            {
                ElmProt.runDemo = false;
                demoThread.interrupt();
                try
                {
                    demoThread.join(2000);
                } catch (InterruptedException e)
                {
                    Thread.currentThread().interrupt();
                }
            }
            /* The Thread object for processing the demo mode loop */
            demoThread = new Thread(CommService.elm, "demo");
            demoThread.start();
        }
    }

    /**
     * set status message in status bar
     *
     * @param resId Resource ID of the text to be displayed
     */
    private void setStatus(int resId)
    {
        setStatus(getString(resId));
    }

    /**
     * set status message in status bar
     *
     * @param subTitle status text to be set
     */
    private void setStatus(CharSequence subTitle)
    {
        final ActionBar actionBar = getSupportActionBar();
        if (actionBar != null)
        {
            actionBar.setSubtitle(subTitle);
            // show action bar to make state change visible
            unHideActionBar();
        }
    }

    /**
     * Select file to be loaded.
     * Shows a custom dialog listing .obd files from the app's external files directory,
     * which the SAF file picker cannot browse on Android 11+ due to scoped storage restrictions.
     */
    private void selectFileToLoad()
    {
        File filesDir = getExternalFilesDir(null);
        File[] obdFiles = (filesDir != null)
            ? filesDir.listFiles((dir, name) -> name.toLowerCase().endsWith(".obd"))
            : null;

        if (obdFiles == null || obdFiles.length == 0)
        {
            Toast.makeText(this, R.string.no_obd_files_found, Toast.LENGTH_SHORT).show();
            return;
        }

        Arrays.sort(obdFiles, new Comparator<File>()
        {
            @Override
            public int compare(File a, File b)
            {
                return a.getName().compareTo(b.getName());
            }
        });
        final String[] fileNames = new String[obdFiles.length];
        for (int i = 0; i < obdFiles.length; i++)
        {
            fileNames[i] = obdFiles[i].getName();
        }
        final File[] finalFiles = obdFiles;

        new AlertDialog.Builder(this)
            .setTitle(R.string.load)
            .setItems(fileNames, (dialog, which) ->
            {
                Uri uri = FileProvider.getUriForFile(this,
                    getPackageName() + ".provider",
                    finalFiles[which]);
                loadDataFromUri(uri);
            })
            .setNegativeButton(android.R.string.cancel, null)
            .show();
    }

    /**
     * clear all preselections
     */
    private void clearPreselections()
    {
        for (PRESELECT selection : PRESELECT.values())
        {
            prefs.edit().remove(selection.toString()).apply();
        }
    }

    /**
     * Initiate a connect to the selected bluetooth device
     *
     * @param address bluetooth device address
     * @param secure  flag to indicate if the connection shall be secure, or not
     */
    private void connectBtDevice(String address, boolean secure)
    {
        // Get the BluetoothDevice object
        BluetoothDevice device = mBluetoothAdapter.getRemoteDevice(address);
        // Attempt to connect to the device
        mCommService = new BtCommService(this, mHandler);
        mCommService.connect(device, secure);
    }

    /**
     * Initiate a connect to the selected BLE device
     *
     * @param address bluetooth device address
     * @param secure  flag to indicate if the connection shall be secure, or not
     */
    @SuppressLint("NewApi")
    private void connectBleDevice(String address, boolean secure)
    {
        // Get the BluetoothDevice object
        BluetoothDevice device = mBluetoothAdapter.getRemoteLeDevice(address, ADDRESS_TYPE_PUBLIC);
        // Attempt to connect to the device
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN_MR2) {
            mCommService = new BleCommService(this, mHandler);
            mCommService.connect(device, secure);
        }
    }

    /**
     * Initiate a connect to the selected network device
     *
     * @param address IP device address
     * @param port    IP port to connect to
     */
    private void connectNetworkDevice(String address, int port)
    {
        // Attempt to connect to the device
        mCommService = new NetworkCommService(this, mHandler);
        ((NetworkCommService) mCommService).connect(address, port);
    }

    /**
     * Activate desired OBD service
     *
     * @param newObdService OBD service ID to be activated
     */
    private void setObdService(int newObdService, CharSequence menuTitle)
    {
        // the misfire counts are only read while their screen is shown
        ObdProt.misfireWanted = false;
        misfireScreen = false;
        View listHeader = mListView != null ? mListView.findViewById(R.id.list_header) : null;
        if (listHeader != null)
        {
            listHeader.setVisibility(View.GONE);
        }
        if (newObdService != ObdProt.OBD_SVC_NONE)
        {
            leavePanel();
        }

        // remember this as current OBD service
        obdService = newObdService;
        ignoreNrcs = false;
        sensorHintShown = false;
        sensorListOpened_ms = System.currentTimeMillis();
        updateSensorMenu();

        // set list view
        setContentView(mListView);
        getListView().setOnItemLongClickListener(this);
        getListView().setMultiChoiceModeListener(this);
        getListView().setChoiceMode(ListView.CHOICE_MODE_SINGLE);

        // set title
        final ActionBar ab = getSupportActionBar();
        if (ab != null)
        {
            // title specified ... show it
            if (menuTitle != null)
            {
                ab.setTitle(menuTitle);
            } else
            {
                // no title specified, set to app name if no service set
                if (newObdService == ElmProt.OBD_SVC_NONE)
                {
                    ab.setTitle(getString(R.string.app_name));
                }
            }
        }
        // set protocol service
        CommService.elm.setService(newObdService, (getMode() != MODE.FILE && getMode() != MODE.OFFLINE));
        // show / hide freeze frame selector */
        Spinner ff_selector = findViewById(R.id.ff_selector);
        ff_selector.setOnItemSelectedListener(ff_selected);
        ff_selector.setAdapter(mDfcAdapter);
        ff_selector.setVisibility(
                newObdService == ObdProt.OBD_SVC_FREEZEFRAME ? View.VISIBLE : View.GONE);
        // set corresponding list adapter
        switch (newObdService)
        {
            case ObdProt.OBD_SVC_DATA:
                getListView().setChoiceMode(ListView.CHOICE_MODE_MULTIPLE_MODAL);
                // no break here
            case ObdProt.OBD_SVC_FREEZEFRAME:
                currDataAdapter = mPidAdapter;
                break;

            case ObdProt.OBD_SVC_PENDINGCODES:
            case ObdProt.OBD_SVC_PERMACODES:
            case ObdProt.OBD_SVC_READ_CODES:
                // NOT all DFC modes are supported by all vehicles, disable NRC handling for this request
                ignoreNrcs = true;
                currDataAdapter = mDfcAdapter;
                Toast.makeText(this, getString(R.string.long_press_dfc_hint), Toast.LENGTH_LONG).show();
                break;

            case ObdProt.OBD_SVC_CTRL_MODE:
                currDataAdapter = mTidAdapter;
                break;

            case ObdProt.OBD_SVC_NONE:
                showHomeScreen();
                // intentionally no break to initialize adapter
            case ObdProt.OBD_SVC_VEH_INFO:
                currDataAdapter = mVidAdapter;
                break;
        }

        // un-filter display
        setFiltered(false);

        setListAdapter(currDataAdapter);

        // remember this as last selected service
        if (newObdService > ObdProt.OBD_SVC_NONE)
        {
            prefs.edit().putInt(PRESELECT.LAST_SERVICE.toString(), newObdService).apply();
        }
    }

    /**
     * Filter display items to just the selected ones
     */
    private void setFiltered(boolean filtered)
    {
        if (filtered)
        {
            TreeSet<Integer> selPids = new TreeSet<>();
            int[] selectedPositions = getSelectedPositions();
            for (int pos : selectedPositions)
            {
                EcuDataPv pv = (EcuDataPv) currDataAdapter.getItem(pos);
                selPids.add(pv != null ? pv.getAsInt(EcuDataPv.FID_PID) : 0);
            }
            currDataAdapter.filterPositions(selectedPositions);

            if (currDataAdapter == mPidAdapter)
                setFixedPids(selPids);
        } else
        {
            if (currDataAdapter == mPidAdapter)
                ObdProt.resetFixedPid();

            /* Return to original PV list */
            if (currDataAdapter == mPidAdapter)
            {
                currDataAdapter.setPvList(ObdProt.PidPvs);
                // append plugin measurements to data list
                currDataAdapter.addAll(mPluginPvs.values());
            } else if (currDataAdapter == mVidAdapter)
                currDataAdapter.setPvList(ObdProt.VidPvs);
            else if (currDataAdapter == mDfcAdapter)
                currDataAdapter.setPvList(ObdProt.tCodes);
            else if (currDataAdapter == mPluginDataAdapter)
                currDataAdapter.setPvList(mPluginPvs);

        }
    }

    /**
     * get the Position in model of the selected items
     *
     * @return Array of selected item positions
     */
    private int[] getSelectedPositions()
    {
        int[] selectedPositions;
        // SparseBoolArray - what a garbage data type to return ...
        final SparseBooleanArray checkedItems = getListView().getCheckedItemPositions();
        // get number of items
        int checkedItemsCount = getListView().getCheckedItemCount();
        // dimension array
        selectedPositions = new int[checkedItemsCount];
        if (checkedItemsCount > 0)
        {
            int j = 0;
            // loop through findings
            for (int i = 0; i < checkedItems.size(); i++)
            {
                // Item position in adapter
                if (checkedItems.valueAt(i))
                {
                    selectedPositions[j++] = checkedItems.keyAt(i);
                }
            }
            // trim to really detected value (workaround for invalid length reported)
            selectedPositions = Arrays.copyOf(selectedPositions, j);
        }
        String strPreselect = Arrays.toString(selectedPositions);
        log.fine("Preselection: '" + strPreselect + "'");
        // save this as last seleted positions
        prefs.edit().putString(PRESELECT.LAST_ITEMS.toString(), strPreselect)
                .apply();
        return selectedPositions;
    }

    /**
     * Set selection status on specified list item positions
     *
     * @param positions list of positions to be set
     * @return flag if selections could be applied
     */
    private boolean selectDataItems(int[] positions)
    {
        int count;
        int max;
        boolean positionsValid;

        Arrays.sort(positions);
        max = positions.length > 0 ? positions[positions.length - 1] : 0;
        count = getListAdapter().getCount();
        positionsValid = (max < count);
        // if all positions are valid for current list ...
        if (positionsValid)
        {
            // set list items as selected
            for (int i : positions)
            {
                getListView().setItemChecked(i, true);
            }
        }

        // return validity of positions
        return positionsValid;
    }

    /**
     * Handle bluetooth connection established ...
     */
    @SuppressLint("StringFormatInvalid")
    private void onConnect()
    {
        stopDemoService();
        resetElmStatusTracking();

        mode = MODE.ONLINE;
        // Menu visibility will be handled by updateMenuVisibility() call in setMode
        
        setMenuItemEnable(R.id.obd_services, true);
        // display connection status
        setStatus(getString(R.string.title_connected_to, mConnectedDeviceName));
        // send RESET to Elm adapter
        CommService.elm.reset();
    }

    /**
     * Handle bluetooth connection lost ...
     */
    private void onDisconnect()
    {
        if (!isDestroyed())
        {
            resumingConnection = false;
            serviceAfterReconnect = ObdProt.OBD_SVC_NONE;
        }
        resetElmStatusTracking();
        // handle further initialisations
        setMode(MODE.OFFLINE);
    }

    /**
     * Forget everything known about the ELM status of the previous connection
     */
    private void resetElmStatusTracking()
    {
        mHandler.removeCallbacks(showPendingElmState);
        pendingElmState = null;
        elmDataSeen = false;
        elmProblemShown = false;
        ecuDisplayState = ElmProt.STAT.UNDEFINED;
    }

    /**
     * Get display name of an ELM protocol state
     *
     * @param state ELM protocol state
     * @return state name as shown to the user
     */
    private String getElmStateName(ElmProt.STAT state)
    {
        return getResources().getStringArray(R.array.elmcomm_states)[state.ordinal()];
    }

    /**
     * Show the ELM protocol state to the user.
     * <p>
     * During start-up every state is shown. Once vehicle data has been received,
     * the status stays on "Connected: Reading..." and short-lived states, like
     * a re-initialisation of the protocol, are only shown if they persist for
     * longer than {@link #ELM_STATE_GRACE_MS}.
     *
     * @param state new ELM protocol state
     */
    private void showElmState(ElmProt.STAT state)
    {
        if (state == ElmProt.STAT.CONNECTED)
        {
            // valid data received: cancel any waiting state
            mHandler.removeCallbacks(showPendingElmState);
            pendingElmState = null;
            elmDataSeen = true;
            elmProblemShown = false;
            ecuDisplayState = state;
            setStatus(R.string.status_connected_reading);
        } else if (!elmDataSeen || elmProblemShown)
        {
            // start-up phase, or a problem is already shown: follow the real state
            ecuDisplayState = state;
            setStatus(getElmStateName(state));
        } else
        {
            // data was flowing: keep calm status, show state only if it persists
            boolean timerRunning = pendingElmState != null;
            pendingElmState = state;
            if (!timerRunning)
            {
                mHandler.postDelayed(showPendingElmState, ELM_STATE_GRACE_MS);
            }
        }
        updateHomePanel();
    }

    /**
     * Show the home screen: the main panel of the vehicle (gauges and tiles), the connection
     * and the navigation to the other screens
     */
    private void showHomeScreen()
    {
        setContentView(R.layout.home_screen);
        panel = new VehiclePanel(this, prefs);
        panelPidCount = -1;

        findViewById(R.id.nav_panel).setOnClickListener(v -> { /* already here */ });
        findViewById(R.id.nav_engine).setOnClickListener(v ->
                openObdService(ObdProt.OBD_SVC_DATA, R.string.nav_engine, R.string.home_live_data_hint));
        findViewById(R.id.nav_misfire).setOnClickListener(v -> showMisfireScreen());
        findViewById(R.id.nav_diagnosis).setOnClickListener(v ->
                openObdService(ObdProt.OBD_SVC_READ_CODES, R.string.nav_diagnosis, 0));
        findViewById(R.id.nav_charts).setOnClickListener(v -> openPanelChart());
        findViewById(R.id.nav_settings).setOnClickListener(v ->
                startActivityForResult(new Intent(this, SettingsActivity.class),
                        REQUEST_SETTINGS));
        findViewById(R.id.panel_status_line).setOnClickListener(v -> showSensorCheck());

        homeElmState = findViewById(R.id.home_elm_state);
        homeEcuState = findViewById(R.id.home_ecu_state);
        homeConnectionToggle = findViewById(R.id.home_connection_toggle);
        homeConnectionToggle.setOnClickListener(v -> toggleConnection());
        homeDemo = findViewById(R.id.home_demo);
        homeDemo.setOnClickListener(v ->
        {
            resumingConnection = false;
            setMode(MODE.DEMO);
        });

        // the panel has its own title: no toolbar, light icons on the dark panel
        ActionBar bar = getSupportActionBar();
        if (bar != null)
        {
            bar.hide();
        }
        setLightSystemBarIcons(true);
        // the panel is looked at while driving: do not let the screen go off
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        updateHomePanel();
        panelTick();
    }

    /**
     * The activity handles rotation itself (the connection must not be interrupted): the panel
     * is built again for the new orientation (tiles per row, size of the gauges)
     */
    @Override
    public void onConfigurationChanged(@androidx.annotation.NonNull android.content.res.Configuration newConfig)
    {
        super.onConfigurationChanged(newConfig);
        if (panel != null && obdService == ObdProt.OBD_SVC_NONE)
        {
            showHomeScreen();
        }
    }

    /**
     * The panel is left for another screen: toolbar and system bar icons as in the rest of the app
     */
    private void leavePanel()
    {
        if (panel == null)
        {
            return;
        }
        panel = null;
        homeElmState = null;
        homeEcuState = null;
        homeConnectionToggle = null;
        homeDemo = null;
        ActionBar bar = getSupportActionBar();
        if (bar != null)
        {
            bar.show();
        }
        setLightSystemBarIcons(false);
        if (!prefs.getBoolean(KEEP_SCREEN_ON, false))
        {
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        }
        // the lists poll all PIDs of the vehicle again
        ObdProt.resetFixedPid();
    }

    /**
     * @param onDarkPanel true: light icons in status and navigation bar (dark panel),
     *                    false: icons as the theme wants them
     */
    private void setLightSystemBarIcons(boolean onDarkPanel)
    {
        androidx.core.view.WindowInsetsControllerCompat controller =
                androidx.core.view.WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView());
        boolean night = (getResources().getConfiguration().uiMode
                         & android.content.res.Configuration.UI_MODE_NIGHT_MASK)
                        == android.content.res.Configuration.UI_MODE_NIGHT_YES;
        boolean darkIcons = !onDarkPanel && !night;
        controller.setAppearanceLightStatusBars(darkIcons);
        controller.setAppearanceLightNavigationBars(darkIcons);
    }

    /**
     * The library needs to know about the vehicle: number of cylinders for the misfire counts,
     * turbo engine for the demo, texts of the misfire counts
     */
    private void applyVehicleProfile()
    {
        VehicleProfile profile = VehicleProfile.from(prefs);
        DemoVehicle.turbo = profile.turbo;
        ObdProt.misfireCylinders = profile.cylinders;
        ObdProt.misfireLabelCurrent = getString(R.string.misfire_label_current);
        ObdProt.misfireLabelAvg10 = getString(R.string.misfire_label_avg10);
    }

    /** @return true if data is coming from the vehicle (or the demo) */
    private boolean isLive()
    {
        if (mode == MODE.DEMO)
        {
            return true;
        }
        if (mode != MODE.ONLINE || !isAdapterLinkUp())
        {
            return false;
        }
        // the adapter must be done with its initialisation and the detection of the vehicle
        switch (CommService.elm.getStatus())
        {
            case ECU_DETECTED:
            case CONNECTED:
            case NODATA:
            case DATAERROR:
            case RXERROR:
            case ERROR:
                return true;
            default:
                return false;
        }
    }

    /**
     * Regular update of the panel: keep the live data running for the values of the panel
     * (only the PIDs it needs, for a fast refresh) and show them
     */
    private void panelTick()
    {
        if (panel == null || obdService != ObdProt.OBD_SVC_NONE)
        {
            return;
        }
        boolean live = isLive();
        if (live)
        {
            if (CommService.elm.getService() != ObdProt.OBD_SVC_DATA)
            {
                CommService.elm.setService(ObdProt.OBD_SVC_DATA, false);
                panelPidCount = -1;
            }
            // limit the polling to the values of the panel; to be repeated when the list of the
            // PIDs of the vehicle becomes known (right after connecting)
            int count = ObdProt.PidPvs.size();
            if (count != panelPidCount)
            {
                panelPidCount = count;
                ObdProt.resetFixedPid();
                Set<Integer> pids = new HashSet<>();
                for (int pid : VehicleMetrics.REQUIRED_PIDS)
                {
                    pids.add(pid);
                }
                setFixedPids(pids);
            }
        }
        panel.refresh(System.currentTimeMillis(), live);
        if (live)
        {
            panel.showStatus(null, null);
        }
    }

    /**
     * Misfire screen: misfire counts per cylinder (Mode 06) and the state of the misfire monitor
     */
    private void showMisfireScreen()
    {
        if (mode == MODE.OFFLINE)
        {
            Toast.makeText(this, R.string.home_connect_first, Toast.LENGTH_SHORT).show();
            return;
        }
        setObdService(ObdProt.OBD_SVC_DATA, getString(R.string.misfire_title));
        misfireScreen = true;
        ObdProt.misfireWanted = true;
        // the live data keeps running for the misfire monitor, slow parameters are not needed
        Set<Integer> pids = new HashSet<>();
        pids.add(0x01);
        pids.add(0x0C);
        pids.add(0x05);
        ObdProt.resetFixedPid();
        setFixedPids(pids);
        currDataAdapter = mMisfireAdapter;
        mMisfireAdapter.setPvList(ObdProt.MisfirePvs);
        appendMisfireMonitor();
        getListView().setChoiceMode(ListView.CHOICE_MODE_NONE);
        setListAdapter(mMisfireAdapter);
        updateMisfireHeader();
    }

    /** add the state of the misfire monitor (PID 01) to the misfire list */
    private void appendMisfireMonitor()
    {
        for (String mnemonic : new String[]{"status_misfires", "status_misfires_41"})
        {
            EcuDataItem item = EcuDataItems.byMnemonic.get(mnemonic);
            if (item != null && item.pv != null && ObdProt.PidPvs.containsValue(item.pv)
                && mMisfireAdapter.getPosition(item.pv) < 0)
            {
                mMisfireAdapter.add(item.pv);
            }
        }
    }

    /** text above the misfire list: what the vehicle reports */
    private void updateMisfireHeader()
    {
        if (!misfireScreen)
        {
            return;
        }
        // monitor state may have become known meanwhile
        appendMisfireMonitor();
        TextView header = mListView.findViewById(R.id.list_header);
        if (header == null)
        {
            return;
        }
        int text;
        if (!isLive())
        {
            text = R.string.misfire_header_offline;
        } else
        {
            switch (ObdProt.getMisfireSupport())
            {
                case SUPPORTED:
                    text = R.string.misfire_header_supported;
                    break;
                case NOT_SUPPORTED:
                    text = R.string.misfire_header_unsupported;
                    break;
                default:
                    text = R.string.misfire_header_reading;
                    break;
            }
        }
        header.setText(text);
        header.setVisibility(View.VISIBLE);

        // what the screen shows, for the log of the app (and the emulator test)
        StringBuilder counts = new StringBuilder();
        for (int i = 0; i < mMisfireAdapter.getCount(); i++)
        {
            Object item = mMisfireAdapter.getItem(i);
            if (item instanceof EcuDataPv)
            {
                counts.append(((EcuDataPv) item).get(EcuDataPv.FID_DESCRIPT)).append(" = ")
                      .append(((EcuDataPv) item).get(EcuDataPv.FID_VALUE)).append("; ");
            }
        }
        String state = ObdProt.getMisfireSupport() + " | " + counts;
        if (!state.equals(lastMisfireLog))
        {
            lastMisfireLog = state;
            android.util.Log.i("AndrOBD.misfire", "misfire: " + state);
        }
    }

    /** last line about the misfire screen in the log */
    private String lastMisfireLog = "";

    /**
     * Charts of the main values of the panel (engine speed, speed, manifold pressure, load,
     * coolant)
     */
    private void openPanelChart()
    {
        if (mode == MODE.OFFLINE || ObdProt.PidPvs.isEmpty())
        {
            chartDiagnosis = "mode " + mode + ", " + ObdProt.PidPvs.size() + " PIDs known";
            Toast.makeText(this, R.string.charts_connect_first, Toast.LENGTH_SHORT).show();
            return;
        }
        int[] selected = panelChartPositions();
        android.util.Log.i("AndrOBD.panel", "charts: " + chartDiagnosis);
        if (selected.length == 0)
        {
            Toast.makeText(this, R.string.charts_connect_first, Toast.LENGTH_SHORT).show();
            return;
        }
        ChartActivity.setAdapter(mPidAdapter);
        Intent intent = new Intent(this, ChartActivity.class);
        intent.putExtra(ChartActivity.POSITIONS, selected);
        intent.putExtra(ChartActivity.LIVE_UPDATE, Set.of(MODE.ONLINE, MODE.DEMO).contains(getMode()));
        startActivityForResult(intent, REQUEST_GRAPH_DISPLAY_DONE);
        dataViewMode = DATA_VIEW_MODE.CHART;
    }

    /** what the last search for the chart values found (log, tests) */
    String chartDiagnosis = "";

    /**
     * @return positions in the list of the live data of the values the panel charts
     */
    int[] panelChartPositions()
    {
        // all sensors which delivered something, with their data series for the chart
        // (setPvList fills the list without creating the series)
        mPidAdapter.setPvList(ObdProt.PidPvs);
        mPidAdapter.addAllDataSeries();
        List<String> wanted = Arrays.asList("engine_speed", "vehicle_speed",
                                            "intake_manifold_pressure", "engine_load_calculated",
                                            "engine_coolant_temperature");
        // by name: the list can hold copies of the data items (one per ECU)
        ArrayList<Integer> positions = new ArrayList<>();
        StringBuilder seen = new StringBuilder();
        for (int pos = 0; pos < mPidAdapter.getCount(); pos++)
        {
            Object item = mPidAdapter.getItem(pos);
            if (item instanceof EcuDataPv)
            {
                EcuDataPv pv = (EcuDataPv) item;
                String mnemonic = String.valueOf(pv.get(EcuDataPv.FID_MNEMONIC));
                boolean series = pv.get(ObdItemAdapter.FID_DATA_SERIES) != null;
                if (seen.length() < 300)
                {
                    seen.append(mnemonic).append(series ? "+" : "-").append(' ');
                }
                if (wanted.contains(mnemonic) && series)
                {
                    positions.add(pos);
                }
            }
        }
        chartDiagnosis = positions.size() + " of " + mPidAdapter.getCount()
                         + " listed, " + ObdProt.PidPvs.size() + " known: " + seen;
        int[] selected = new int[positions.size()];
        for (int i = 0; i < selected.length; i++)
        {
            selected[i] = positions.get(i);
        }
        return selected;
    }

    /**
     * Which of the values the panel needs does the vehicle report? Answer of the engine control
     * unit to "supported PIDs", and to the misfire counts if they were asked for.
     */
    void showSensorCheck()
    {
        String message;
        if (!isLive())
        {
            message = getString(R.string.sensor_check_offline);
        } else if (!ObdProt.isPidSupported(0x0C) && !ObdProt.isPidSupported(0x0D)
                   && !ObdProt.isPidSupported(0x05))
        {
            message = getString(R.string.sensor_check_waiting);
        } else
        {
            StringBuilder text = new StringBuilder();
            VehicleProfile profile = VehicleProfile.from(prefs);
            if (profile.turbo)
            {
                checkLine(text, R.string.check_map, ObdProt.isPidSupported(0x0B));
                checkLine(text, R.string.check_baro, ObdProt.isPidSupported(0x33));
                checkLine(text, R.string.check_boost_ctrl, ObdProt.isPidSupported(0x70));
            }
            checkLine(text, R.string.check_misfire_monitor, ObdProt.isPidSupported(0x01));
            switch (ObdProt.getMisfireSupport())
            {
                case SUPPORTED:
                    checkLine(text, R.string.check_misfire_counts, true);
                    break;
                case NOT_SUPPORTED:
                    checkLine(text, R.string.check_misfire_counts, false);
                    break;
                default:
                    text.append("? ").append(getString(R.string.check_misfire_counts))
                        .append(": ").append(getString(R.string.check_unknown)).append("\n\n");
                    break;
            }
            checkLine(text, R.string.check_rail, ObdProt.isPidSupported(0x23)
                      || ObdProt.isPidSupported(0x59) || ObdProt.isPidSupported(0x22));
            checkLine(text, R.string.check_load, ObdProt.isPidSupported(0x04));
            checkLine(text, R.string.check_trims, ObdProt.isPidSupported(0x06)
                      && ObdProt.isPidSupported(0x07));
            checkLine(text, R.string.check_timing, ObdProt.isPidSupported(0x0E));
            checkLine(text, R.string.check_maf, ObdProt.isPidSupported(0x10));
            checkLine(text, R.string.check_voltage, ObdProt.isPidSupported(0x42));
            if (profile.turbo)
            {
                text.append(getString(R.string.check_boost_note));
            }
            message = text.toString().trim();
        }
        new AlertDialog.Builder(this)
                .setTitle(R.string.sensor_check_title)
                .setMessage(message)
                .setPositiveButton(android.R.string.ok, null)
                .show();
    }

    private void checkLine(StringBuilder text, int labelRes, boolean supported)
    {
        text.append(supported ? "✓ " : "✗ ")
            .append(getString(labelRes))
            .append(": ")
            .append(getString(supported ? R.string.check_yes : R.string.check_no))
            .append("\n\n");
    }

    /**
     * @return true if the connection to the adapter is established (ONLINE mode)
     */
    private boolean isAdapterLinkUp()
    {
        return getMode() == MODE.ONLINE
               && mCommService != null
               && mCommService.getState() == CommService.STATE.CONNECTED;
    }

    /**
     * Open an OBD service from the home screen (needs a connection)
     *
     * @param service  OBD service to be opened
     * @param titleRes title to be shown for the service
     * @param hintRes  optional hint to be shown (0 for none)
     */
    private void openObdService(int service, int titleRes, int hintRes)
    {
        if (mode == MODE.OFFLINE)
        {
            Toast.makeText(this, R.string.home_connect_first, Toast.LENGTH_SHORT).show();
            return;
        }
        setObdService(service, getString(titleRes));
        if (hintRes != 0)
        {
            Toast.makeText(this, hintRes, Toast.LENGTH_LONG).show();
        }
    }

    /**
     * Start or stop the connection to the vehicle (button of the home screen)
     */
    private void toggleConnection()
    {
        resumingConnection = false;
        if (mode == MODE.OFFLINE)
        {
            setMode(MODE.ONLINE);
        } else
        {
            // same as menu item "disconnect"
            if (mCommService != null)
            {
                mCommService.stop();
            }
            setMode(MODE.OFFLINE);
        }
    }

    /**
     * Get the state of the vehicle (ECU) connection as text
     *
     * @return text for the "ECU connection" line of the home screen
     */
    private String getEcuStateText()
    {
        switch (ecuDisplayState)
        {
            case CONNECTED:
                return getString(R.string.home_state_connected);

            case UNDEFINED:
            case INITIALIZING:
            case INITIALIZED:
            case ECU_DETECT:
            case ECU_DETECTED:
            case CONNECTING:
                return getString(R.string.home_state_connecting);

            default:
                return getElmStateName(ecuDisplayState);
        }
    }

    /**
     * Update the connection panel of the home screen (if it is shown)
     */
    private void updateHomePanel()
    {
        // not on the home screen (yet): nothing to update
        if (homeElmState == null || homeEcuState == null
            || homeConnectionToggle == null || homeDemo == null)
        {
            return;
        }

        String elmText;
        String ecuText;
        if (mode == MODE.DEMO)
        {
            elmText = getString(R.string.home_state_demo);
            ecuText = elmText;
        } else if (mode == MODE.ONLINE)
        {
            CommService.STATE linkState =
                    mCommService != null ? mCommService.getState() : CommService.STATE.OFFLINE;
            if (linkState == CommService.STATE.CONNECTED)
            {
                elmText = getString(R.string.home_state_connected);
                ecuText = getEcuStateText();
            } else
            {
                elmText = getString(R.string.home_state_connecting);
                ecuText = getString(R.string.home_state_disconnected);
            }
        } else
        {
            elmText = getString(R.string.home_state_disconnected);
            ecuText = elmText;
        }

        homeElmState.setText(elmText);
        homeEcuState.setText(getString(R.string.panel_ecu_state, ecuText));
        homeConnectionToggle.setText(mode == MODE.OFFLINE ? R.string.home_connect : R.string.home_disconnect);
        // demo can only be started while offline
        homeDemo.setVisibility(mode == MODE.OFFLINE ? View.VISIBLE : View.GONE);

        // state dot: grey offline, yellow connecting, green data, blue demo
        int dot;
        boolean live = isLive();
        if (mode == MODE.DEMO)
        {
            dot = 0xFF5B8DEF;
        } else if (live)
        {
            dot = 0xFF3DD68C;
        } else if (mode == MODE.ONLINE)
        {
            dot = 0xFFF5C451;
        } else
        {
            dot = 0xFF6B7280;
        }
        View dotView = findViewById(R.id.panel_state_dot);
        if (dotView != null)
        {
            dotView.getBackground().mutate().setTint(dot);
        }

        // how to connect
        TextView hint = findViewById(R.id.panel_hint);
        if (hint != null)
        {
            int hintText;
            if (mode == MODE.DEMO)
            {
                hintText = R.string.panel_hint_demo;
            } else if (CommService.medium == CommService.MEDIUM.NETWORK)
            {
                hintText = R.string.panel_hint_wifi;
            } else if (CommService.medium == CommService.MEDIUM.USB)
            {
                hintText = R.string.panel_hint_usb;
            } else
            {
                hintText = R.string.panel_hint_bt;
            }
            hint.setText(hintText);
        }
        if (panel != null && !live)
        {
            panel.showStatus(getString(mode == MODE.ONLINE ? R.string.panel_status_connecting
                                                           : R.string.panel_status_offline),
                             VehiclePanel.Level.INFO);
        }
    }

    /**
     * Property change listener to ELM-Protocol
     *
     * @param evt the property change event to be handled
     */
    public void propertyChange(PropertyChangeEvent evt)
    {
        /* handle protocol status changes */
        if (ElmProt.PROP_STATUS.equals(evt.getPropertyName()))
        {
            // forward property change to the UI Activity
            Message msg = mHandler.obtainMessage(MESSAGE_OBD_STATE_CHANGED);
            msg.obj = evt;
            mHandler.sendMessage(msg);
        } else
        {
            if (ElmProt.PROP_NUM_CODES.equals(evt.getPropertyName()))
            {
                // forward property change to the UI Activity
                Message msg = mHandler.obtainMessage(MESSAGE_OBD_NUMCODES);
                msg.obj = evt;
                mHandler.sendMessage(msg);
            } else
            {
                if (ElmProt.PROP_ECU_ADDRESS.equals(evt.getPropertyName()))
                {
                    // forward property change to the UI Activity
                    Message msg = mHandler.obtainMessage(MESSAGE_OBD_ECUS);
                    msg.obj = evt;
                    mHandler.sendMessage(msg);
                } else
                {
                    if (ObdProt.PROP_NRC.equals(evt.getPropertyName()))
                    {
                        // forward property change to the UI Activity
                        Message msg = mHandler.obtainMessage(MESSAGE_OBD_NRC);
                        msg.obj = evt;
                        mHandler.sendMessage(msg);
                    }
                }
            }
        }
    }

    /**
     * clear OBD fault codes after a warning
     * confirmation dialog is shown and the operation is confirmed
     */
    private void clearObdFaultCodes()
    {
        dlgBuilder
                .setIcon(android.R.drawable.ic_dialog_info)
                .setTitle(R.string.obd_clearcodes)
                .setMessage(R.string.obd_clear_info)
                .setPositiveButton(android.R.string.yes,
                        new DialogInterface.OnClickListener()
                        {
                            @Override
                            public void onClick(DialogInterface dialog, int which)
                            {
                                // set service CLEAR_CODES to clear the codes
                                CommService.elm.setService(ObdProt.OBD_SVC_CLEAR_CODES);
                                // set service READ_CODES to re-read the codes
                                CommService.elm.setService(ObdProt.OBD_SVC_READ_CODES);
                            }
                        })
                .setNegativeButton(android.R.string.no, null)
                .show();
    }

    /**
     * confirm OBD test control
     * confirmation dialog is shown and the operation is confirmed
     */
    private void confirmObdTestControl(String testControlName, int service, int tid)
    {
        dlgBuilder
                .setIcon(android.R.drawable.ic_dialog_alert)
                .setTitle(testControlName)
                .setMessage(R.string.obd_test_confirm)
                .setPositiveButton(android.R.string.yes,
                        new DialogInterface.OnClickListener()
                        {
                            @Override
                            public void onClick(DialogInterface dialog, int which)
                            {
                                runObdTestControl(testControlName, service, tid);
                            }
                        })
                .setNegativeButton(android.R.string.no, null)
                .show();
    }

    /**
     * perform OBD test control
     * confirmation dialog is shown and the operation is confirmed
     */
    private void runObdTestControl(String testControlName, int service, int tid)
    {
        // start desired test TID
        char[] emptyBuffer = {};
        CommService.elm.writeTelegram(emptyBuffer, service, tid);

        // Show test progress message
        dlgBuilder
                .setIcon(android.R.drawable.ic_dialog_info)
                .setTitle(testControlName)
                .setMessage(R.string.obd_test_progress)
                .setPositiveButton(android.R.string.ok,
                        new DialogInterface.OnClickListener()
                        {
                            @Override
                            public void onClick(DialogInterface dialog, int which)
                            {
                            }
                        })
                .setNegativeButton(null, null)
                .show();
    }

    /**
     * Set new data view mode
     *
     * @param dataViewMode new data view mode
     */
    private void setDataViewMode(DATA_VIEW_MODE dataViewMode)
    {
        // if this is a real change ...
        if (dataViewMode != this.dataViewMode)
        {
            log.info(String.format("Set view mode: %s -> %s", this.dataViewMode, dataViewMode));

            switch (dataViewMode)
            {
                case LIST:
                    setFiltered(false);
                    getListView().setChoiceMode(ListView.CHOICE_MODE_MULTIPLE_MODAL);
                    this.dataViewMode = dataViewMode;
                    break;

                case FILTERED:
                    if (getListView().getCheckedItemCount() > 0)
                    {
                        setFiltered(true);
                        getListView().setChoiceMode(ListView.CHOICE_MODE_SINGLE);
                        this.dataViewMode = dataViewMode;
                    }
                    break;

                case HEADUP:
                case DASHBOARD:
                    if (getListView().getCheckedItemCount() > 0)
                    {
                        DashBoardActivity.setAdapter(getListAdapter());
                        Intent intent = new Intent(this, DashBoardActivity.class);
                        intent.putExtra(DashBoardActivity.POSITIONS, getSelectedPositions());
                        intent.putExtra(DashBoardActivity.RES_ID,
                                dataViewMode == DATA_VIEW_MODE.DASHBOARD
                                        ? R.layout.dashboard
                                        : R.layout.head_up);
                        startActivityForResult(intent, REQUEST_GRAPH_DISPLAY_DONE);
                        this.dataViewMode = dataViewMode;
                    }
                    break;

                case CHART:
                    if (getListView().getCheckedItemCount() > 0)
                    {
                        ChartActivity.setAdapter(getListAdapter());
                        Intent intent = new Intent(this, ChartActivity.class);
                        intent.putExtra(ChartActivity.POSITIONS, getSelectedPositions());
                        intent.putExtra(ChartActivity.LIVE_UPDATE, Set.of(MODE.ONLINE, MODE.DEMO).contains(getMode()));
                        startActivityForResult(intent, REQUEST_GRAPH_DISPLAY_DONE);
                        this.dataViewMode = dataViewMode;
                    }
                    break;
            }

            // remember this as the last data view mode (if not regular list)
            if (dataViewMode != DATA_VIEW_MODE.LIST)
            {
                prefs.edit().putString(PRESELECT.LAST_VIEW_MODE.toString(), dataViewMode.toString())
                        .apply();
            }
        }
    }

    @Override
    public void onDataListUpdate(String csvString)
    {
        log.log(Level.FINE, "PluginDataList: " + csvString);
        // append unknown items to list of known items
        synchronized (mPluginPvs)
        {
            for (String csvLine : csvString.split("\n"))
            {
                String[] fields = csvLine.split(";");
                if (fields.length >= Plugin.CsvField.values().length)
                {
                    // check if PV already is known ...
                    PluginDataPv pv = (PluginDataPv) mPluginPvs.get(fields[Plugin.CsvField.MNEMONIC.ordinal()]);
                    // if not, create a new one
                    if (pv == null)
                    {
                        pv = new PluginDataPv();
                    }
                    // fill field content
                    for (Plugin.CsvField fld : Plugin.CsvField.values())
                    {
                        try
                        {
                            // if content is numeric, set numeric value
                            Double value = Double.valueOf(fields[fld.ordinal()]);
                            pv.put(csvFidMap[fld.ordinal()], value);
                        } catch (Exception ex)
                        {
                            pv.put(csvFidMap[fld.ordinal()], fields[fld.ordinal()]);
                        }
                    }
                    // add/update into pv list
                    mPluginPvs.put(pv.getKeyValue(), pv);
                }
            }
        }
    }

    @Override
    public void onDataUpdate(String key, String value)
    {
        log.log(Level.FINE, "PluginData: " + key + "=" + value);
        // Update value of plugin data item
        synchronized (mPluginPvs)
        {
            ProcessVar pv = (ProcessVar) mPluginPvs.get(key);
            if (pv != null)
            {
                try
                {
                    // if content is numeric, set numeric value
                    Double numVal = Double.valueOf(value);
                    pv.put(EcuDataPv.FIELDS[EcuDataPv.FID_VALUE], numVal);
                } catch (Exception ex)
                {
                    pv.put(EcuDataPv.FIELDS[EcuDataPv.FID_VALUE], value);
                }
            }
        }
    }

    /*
     * Implementations of PluginManager data interface callbacks
     */

    /**
     * operating modes
     */
    public enum MODE
    {
        OFFLINE,//< OFFLINE mode
        ONLINE,    //< ONLINE mode
        DEMO,    //< DEMO mode
        FILE,   //< FILE mode
    }

    /**
     * data view modes
     */
    public enum DATA_VIEW_MODE
    {
        LIST,       //< data list (un-filtered)
        FILTERED,   //< data list (filtered)
        DASHBOARD,  //< dashboard
        HEADUP,     //< Head up display
        CHART,        //< Chart display
    }

    /**
     * Preselection types
     */
    public enum PRESELECT
    {
        LAST_DEV_ADDRESS,
        LAST_ECU_ADDRESS,
        LAST_SERVICE,
        LAST_ITEMS,
        LAST_VIEW_MODE,
    }
}
