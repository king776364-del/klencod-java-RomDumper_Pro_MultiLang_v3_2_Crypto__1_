package com.alhatami.romdumper;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Debug;
import android.os.Environment;
import android.provider.Settings;
import android.text.InputType;
import android.text.TextUtils;
import android.util.Base64;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.BufferedReader;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import javax.crypto.Cipher;
import javax.crypto.spec.SecretKeySpec;

public class MainActivity extends Activity {

    // عنوان محفظة العملات الرقمية وسعر الترقية (25 عملة رقمية)
    public static final String CRYPTO_WALLET_ADDRESS = "0x5FfD1e0DE3AE9cf98F57C9dc04972058f7349231";
    public static final String LICENSE_PRICE_CRYPTO = "25 عملة رقمية (25 Crypto)";

    // مفتاح التشفير الداخلي لحماية حالة التفعيل وعدد المحاولات
    private static final String SEC_PREF = "rd_sec_vault_v3";
    private static final String KEY_DUMP_COUNT = "k_dc_991";
    private static final String KEY_PRO_TOKEN = "k_pt_774";
    private static final String KEY_INTEGRITY_HASH = "k_ih_552";
    private static final String KEY_LANG = "k_lang_101";
    private static final String AES_SEED = "AlHatamiRomSec26";

    private EditText etOutputDir;
    private EditText etThreads;
    private CheckBox cbTurboStore;
    private CheckBox cbCreateZip;
    private CheckBox cbEssentialOnly;
    private Button btnStartDump;
    private Button btnUpgradePro;
    private Button btnLanguage;
    private Button btnWatchAd;
    private ProgressBar progressBar;
    private TextView tvStatus;
    private TextView tvPlanBadge;
    private TextView tvLog;
    private TextView tvBannerAd;

    private volatile boolean isRunning = false;
    private ExecutorService dumpExecutor;

    private static final Set<String> EXCLUDED_PARTITIONS = new HashSet<String>(Arrays.asList(
            "userdata", "sda", "sdb", "sdc", "sdd", "sde", "sdf",
            "mmcblk0", "mmcblk1", "cache", "metadata"
    ));

    private static final Set<String> ESSENTIAL_PREFIXES = new HashSet<String>(Arrays.asList(
            "boot", "vendor_boot", "init_boot", "super", "vbmeta", "dtbo",
            "recovery", "preloader", "lk", "logo", "tee", "scp", "sspm",
            "spmfw", "mcupm", "gz", "md1img", "md1dsp", "nvram", "nvdata",
            "nvcfg", "protect1", "protect2", "persist", "proinfo", "seccfg",
            "sec1", "efuse", "expdb", "frp", "para", "misc"
    ));

    @Override
    protected void attachBaseContext(Context newBase) {
        SharedPreferences prefs = newBase.getSharedPreferences(SEC_PREF, MODE_PRIVATE);
        String lang = prefs.getString(KEY_LANG, "");
        if (!TextUtils.isEmpty(lang)) {
            Locale locale = new Locale(lang);
            Locale.setDefault(locale);
            Configuration config = new Configuration(newBase.getResources().getConfiguration());
            config.setLocale(locale);
            super.attachBaseContext(newBase.createConfigurationContext(config));
            return;
        }
        super.attachBaseContext(newBase);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        if (!performSecurityCheck()) {
            showSecurityTamperAlert();
            return;
        }

        setContentView(R.layout.activity_main);

        etOutputDir = findViewById(R.id.etOutputDir);
        etThreads = findViewById(R.id.etThreads);
        cbTurboStore = findViewById(R.id.cbTurboStore);
        cbCreateZip = findViewById(R.id.cbCreateZip);
        cbEssentialOnly = findViewById(R.id.cbEssentialOnly);
        btnStartDump = findViewById(R.id.btnStartDump);
        btnUpgradePro = findViewById(R.id.btnUpgradePro);
        btnLanguage = findViewById(R.id.btnLanguage);
        btnWatchAd = findViewById(R.id.btnWatchAd);
        progressBar = findViewById(R.id.progressBar);
        tvStatus = findViewById(R.id.tvStatus);
        tvPlanBadge = findViewById(R.id.tvPlanBadge);
        tvLog = findViewById(R.id.tvLog);
        tvBannerAd = findViewById(R.id.tvBannerAd);

        File defaultOut = new File(Environment.getExternalStorageDirectory(), "RomDump");
        etOutputDir.setText(defaultOut.getAbsolutePath());
        etThreads.setText("4");
        cbEssentialOnly.setChecked(true);
        cbTurboStore.setChecked(true);
        cbCreateZip.setChecked(true);

        refreshLicenseUi();
        setupAdsSection();
        requestStoragePermissionsIfNeeded();

        btnLanguage.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showLanguageDialog();
            }
        });

        btnUpgradePro.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showUpgradeDialog();
            }
        });

        btnWatchAd.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showSimulatedInterstitialAd();
            }
        });

        btnStartDump.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (!performSecurityCheck()) {
                    showSecurityTamperAlert();
                    return;
                }
                if (!canPerformDump()) {
                    showUpgradeDialog();
                    return;
                }
                if (!isRunning) {
                    startDumpProcess();
                } else {
                    appendLog(getString(R.string.log_already_running));
                }
            }
        });
    }

    private void requestStoragePermissionsIfNeeded() {
        if (Build.VERSION.SDK_INT >= 23) {
            List<String> needed = new ArrayList<String>();
            if (checkSelfPermission(android.Manifest.permission.READ_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
                needed.add(android.Manifest.permission.READ_EXTERNAL_STORAGE);
            }
            if (checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
                needed.add(android.Manifest.permission.WRITE_EXTERNAL_STORAGE);
            }
            if (!needed.isEmpty()) {
                requestPermissions(needed.toArray(new String[0]), 2026);
            }
        }
        if (Build.VERSION.SDK_INT >= 30 && !Environment.isExternalStorageManager()) {
            try {
                Intent intent = new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION);
                intent.setData(Uri.parse("package:" + getPackageName()));
                startActivity(intent);
            } catch (Exception ignored) {
            }
        }
    }

    // ==================== نظام الحماية الفائقة ومكافحة التهكير ====================
    private boolean performSecurityCheck() {
        try {
            String[] blockedPackages = new String[]{
                    "com.chelpus.lackypatch",
                    "com.dimonvideo.luckypatcher",
                    "com.forpda.lp",
                    "ru.gvb.luckypatcher",
                    "com.android.vending.billing.InAppBillingService.LUCK",
                    "com.android.vending.billing.InAppBillingService.LOCK",
                    "de.robv.android.xposed.installer",
                    "org.meowcat.edxposed.manager",
                    "org.lsposed.manager"
            };
            PackageManager pm = getPackageManager();
            for (String pkg : blockedPackages) {
                try {
                    pm.getPackageInfo(pkg, 0);
                    return false;
                } catch (PackageManager.NameNotFoundException ignored) {
                }
            }

            if (Debug.isDebuggerConnected() || Debug.waitingForDebugger()) {
                return false;
            }

            PackageInfo pkgInfo = pm.getPackageInfo(getPackageName(), PackageManager.GET_SIGNATURES);
            if (pkgInfo.signatures == null || pkgInfo.signatures.length == 0) {
                return false;
            }
            String currentSigHash = sha256(pkgInfo.signatures[0].toByteArray());
            SharedPreferences prefs = getSharedPreferences(SEC_PREF, MODE_PRIVATE);
            String savedSig = prefs.getString("sig_anchor", null);
            if (savedSig == null) {
                prefs.edit().putString("sig_anchor", encryptString(currentSigHash)).apply();
            } else {
                String decryptedSig = decryptString(savedSig);
                if (!currentSigHash.equals(decryptedSig)) {
                    return false;
                }
            }

            return verifyVaultIntegrity();
        } catch (Exception e) {
            return false;
        }
    }

    private void showSecurityTamperAlert() {
        new AlertDialog.Builder(this)
                .setTitle("Security Alert / تنبيه أمني")
                .setMessage("Tampering, patching tool (Lucky Patcher), or modified APK signature detected. Execution blocked.\n\nتم اكتشاف أداة تعديل أو محاولة تهكير للتطبيق. تم إيقاف التشغيل لحماية النظام.")
                .setCancelable(false)
                .setPositiveButton("Exit / خروج", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        finishAffinity();
                        System.exit(0);
                    }
                })
                .show();
    }

    private String getDeviceBindingId() {
        String androidId = Settings.Secure.getString(getContentResolver(), Settings.Secure.ANDROID_ID);
        if (androidId == null) androidId = "unknown_dev";
        return sha256((androidId + ":" + Build.BOARD + ":" + Build.HARDWARE).getBytes(StandardCharsets.UTF_8));
    }

    private boolean isProUnlocked() {
        SharedPreferences prefs = getSharedPreferences(SEC_PREF, MODE_PRIVATE);
        String encToken = prefs.getString(KEY_PRO_TOKEN, "");
        if (TextUtils.isEmpty(encToken)) return false;
        String dec = decryptString(encToken);
        String expected = "PRO_ACTIVE_" + getDeviceBindingId().substring(0, 16);
        return expected.equals(dec) && verifyVaultIntegrity();
    }

    private int getFreeDumpsUsed() {
        SharedPreferences prefs = getSharedPreferences(SEC_PREF, MODE_PRIVATE);
        String encCount = prefs.getString(KEY_DUMP_COUNT, "");
        if (TextUtils.isEmpty(encCount)) return 0;
        try {
            return Integer.parseInt(decryptString(encCount));
        } catch (Exception e) {
            return 99;
        }
    }

    private void incrementDumpCount() {
        int next = getFreeDumpsUsed() + 1;
        saveVaultState(next, isProUnlocked());
    }

    private void saveVaultState(int count, boolean pro) {
        SharedPreferences prefs = getSharedPreferences(SEC_PREF, MODE_PRIVATE);
        String devId = getDeviceBindingId();
        String proVal = pro ? ("PRO_ACTIVE_" + devId.substring(0, 16)) : "FREE_PLAN";
        String rawCheck = devId + "|" + count + "|" + proVal;
        String integrity = sha256(rawCheck.getBytes(StandardCharsets.UTF_8));

        prefs.edit()
                .putString(KEY_DUMP_COUNT, encryptString(String.valueOf(count)))
                .putString(KEY_PRO_TOKEN, encryptString(proVal))
                .putString(KEY_INTEGRITY_HASH, encryptString(integrity))
                .apply();
    }

    private boolean verifyVaultIntegrity() {
        SharedPreferences prefs = getSharedPreferences(SEC_PREF, MODE_PRIVATE);
        String encIntegrity = prefs.getString(KEY_INTEGRITY_HASH, "");
        if (TextUtils.isEmpty(encIntegrity)) {
            saveVaultState(0, false);
            return true;
        }
        try {
            String savedIntegrity = decryptString(encIntegrity);
            int count = Integer.parseInt(decryptString(prefs.getString(KEY_DUMP_COUNT, encryptString("0"))));
            String proVal = decryptString(prefs.getString(KEY_PRO_TOKEN, encryptString("FREE_PLAN")));
            String rawCheck = getDeviceBindingId() + "|" + count + "|" + proVal;
            String expectedIntegrity = sha256(rawCheck.getBytes(StandardCharsets.UTF_8));
            return expectedIntegrity.equals(savedIntegrity);
        } catch (Exception e) {
            return false;
        }
    }

    private boolean canPerformDump() {
        if (isProUnlocked()) return true;
        return getFreeDumpsUsed() < 1;
    }

    public String generateExpectedActivationCode() {
        String raw = "ALHATAMI_PRO_25CRYPTO_" + getDeviceBindingId();
        return sha256(raw.getBytes(StandardCharsets.UTF_8)).substring(0, 12).toUpperCase(Locale.US);
    }

    private void refreshLicenseUi() {
        if (isProUnlocked()) {
            tvPlanBadge.setText(getString(R.string.plan_pro_active));
            tvPlanBadge.setBackgroundColor(0xFF1B5E20);
            btnUpgradePro.setVisibility(View.GONE);
            tvBannerAd.setVisibility(View.GONE);
            btnWatchAd.setVisibility(View.GONE);
        } else {
            int used = getFreeDumpsUsed();
            int remaining = Math.max(0, 1 - used);
            tvPlanBadge.setText(getString(R.string.plan_free_status, remaining));
            tvPlanBadge.setBackgroundColor(0xFFB71C1C);
            btnUpgradePro.setVisibility(View.VISIBLE);
        }
    }

    // ==================== نظام الدفع بالعملات الرقمية (25 عملة رقمية) ====================
    private void showUpgradeDialog() {
        final String deviceCode = getDeviceBindingId().substring(0, 10).toUpperCase(Locale.US);

        LinearLayout container = new LinearLayout(this);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setPadding(40, 24, 40, 16);

        TextView tvInfo = new TextView(this);
        tvInfo.setText(getString(R.string.upgrade_dialog_body, LICENSE_PRICE_CRYPTO, deviceCode, CRYPTO_WALLET_ADDRESS));
        tvInfo.setTextSize(14f);
        tvInfo.setTextIsSelectable(true);
        container.addView(tvInfo);

        final EditText etKey = new EditText(this);
        etKey.setHint(getString(R.string.enter_activation_code_hint));
        etKey.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS);
        container.addView(etKey);

        new AlertDialog.Builder(this)
                .setTitle(getString(R.string.upgrade_dialog_title))
                .setView(container)
                .setPositiveButton(getString(R.string.btn_pay_paypal), new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        copyCryptoWalletAddress();
                    }
                })
                .setNeutralButton(getString(R.string.btn_activate_code), new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        String entered = etKey.getText().toString().trim().toUpperCase(Locale.US);
                        if (entered.equals(generateExpectedActivationCode())) {
                            saveVaultState(getFreeDumpsUsed(), true);
                            refreshLicenseUi();
                            Toast.makeText(MainActivity.this, getString(R.string.msg_pro_activated), Toast.LENGTH_LONG).show();
                        } else {
                            Toast.makeText(MainActivity.this, getString(R.string.msg_invalid_code), Toast.LENGTH_LONG).show();
                        }
                    }
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void copyCryptoWalletAddress() {
        try {
            ClipboardManager clipboard = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (clipboard != null) {
                ClipData clip = ClipData.newPlainText("Crypto Wallet Address", CRYPTO_WALLET_ADDRESS);
                clipboard.setPrimaryClip(clip);
            }
            Toast.makeText(this, "Copied: " + CRYPTO_WALLET_ADDRESS, Toast.LENGTH_LONG).show();
        } catch (Exception e) {
            Toast.makeText(this, CRYPTO_WALLET_ADDRESS, Toast.LENGTH_LONG).show();
        }
    }

    // ==================== نظام الإعلانات الجاهز للربط ====================
    private void setupAdsSection() {
        if (isProUnlocked()) {
            tvBannerAd.setVisibility(View.GONE);
            btnWatchAd.setVisibility(View.GONE);
            return;
        }
        tvBannerAd.setVisibility(View.VISIBLE);
        btnWatchAd.setVisibility(View.VISIBLE);
        tvBannerAd.setText(getString(R.string.ad_banner_placeholder));
    }

    private void showSimulatedInterstitialAd() {
        new AlertDialog.Builder(this)
                .setTitle(getString(R.string.ad_interstitial_title))
                .setMessage(getString(R.string.ad_interstitial_desc))
                .setPositiveButton(getString(R.string.btn_pay_paypal), new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        copyCryptoWalletAddress();
                    }
                })
                .setNegativeButton(android.R.string.ok, null)
                .show();
    }

    // ==================== اختيار اللغة (العربية، الإنجليزية، وجميع اللغات) ====================
    private void showLanguageDialog() {
        final String[] langNames = new String[]{
                "العربية (Arabic)",
                "English (الإنجليزية)",
                "Español (الإسبانية)",
                "Français (الفرنسية)",
                "Русский (الروسية)",
                "Türkçe (التركية)",
                "中文 (الصينية)"
        };
        final String[] langCodes = new String[]{"ar", "en", "es", "fr", "ru", "tr", "zh"};

        new AlertDialog.Builder(this)
                .setTitle(getString(R.string.select_language))
                .setItems(langNames, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        getSharedPreferences(SEC_PREF, MODE_PRIVATE)
                                .edit()
                                .putString(KEY_LANG, langCodes[which])
                                .apply();
                        recreate();
                    }
                })
                .show();
    }

    // ==================== تشفير AES & SHA-256 ====================
    private String encryptString(String plain) {
        try {
            SecretKeySpec key = new SecretKeySpec(AES_SEED.getBytes(StandardCharsets.UTF_8), "AES");
            Cipher cipher = Cipher.getInstance("AES");
            cipher.init(Cipher.ENCRYPT_MODE, key);
            return Base64.encodeToString(cipher.doFinal(plain.getBytes(StandardCharsets.UTF_8)), Base64.NO_WRAP);
        } catch (Exception e) {
            return "";
        }
    }

    private String decryptString(String enc) {
        try {
            SecretKeySpec key = new SecretKeySpec(AES_SEED.getBytes(StandardCharsets.UTF_8), "AES");
            Cipher cipher = Cipher.getInstance("AES");
            cipher.init(Cipher.DECRYPT_MODE, key);
            return new String(cipher.doFinal(Base64.decode(enc, Base64.NO_WRAP)), StandardCharsets.UTF_8);
        } catch (Exception e) {
            return "";
        }
    }

    private String sha256(byte[] input) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(input);
            StringBuilder sb = new StringBuilder();
            for (byte b : digest) {
                sb.append(String.format(Locale.US, "%02x", b));
            }
            return sb.toString();
        } catch (Exception e) {
            return "";
        }
    }

    // ==================== محرك استخراج الروم الأساسي ====================
    private void startDumpProcess() {
        final String outDirPath = etOutputDir.getText().toString().trim();
        if (TextUtils.isEmpty(outDirPath)) {
            appendLog(getString(R.string.err_empty_dir));
            return;
        }

        int threadCount = 4;
        try {
            threadCount = Integer.parseInt(etThreads.getText().toString().trim());
            if (threadCount < 1) threadCount = 1;
            else if (threadCount > 16) threadCount = 16;
        } catch (NumberFormatException e) {
            threadCount = 4;
        }

        final int finalThreads = threadCount;
        final boolean turboStore = cbTurboStore.isChecked();
        final boolean createZip = cbCreateZip.isChecked();
        final boolean essentialOnly = cbEssentialOnly.isChecked();

        isRunning = true;
        setUiRunning(true);
        tvLog.setText("");
        updateStatus(getString(R.string.status_checking_root));
        appendLog(getString(R.string.log_starting_dump));

        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    String rootCheck = runRootCommand("id");
                    if (rootCheck == null || !rootCheck.contains("uid=0")) {
                        appendLog(getString(R.string.err_no_root));
                        updateStatus(getString(R.string.status_root_failed));
                        finishProcess();
                        return;
                    }
                    appendLog(getString(R.string.log_root_ok));

                    String partsDir = findPartitionsDirectory();
                    if (partsDir == null) {
                        appendLog(getString(R.string.err_no_parts_dir));
                        updateStatus(getString(R.string.status_parts_not_found));
                        finishProcess();
                        return;
                    }
                    appendLog("Directory: " + partsDir);

                    List<String> allPartitions = listPartitions(partsDir);
                    if (allPartitions.isEmpty()) {
                        appendLog(getString(R.string.err_empty_parts));
                        updateStatus(getString(R.string.status_no_parts));
                        finishProcess();
                        return;
                    }

                    List<String> partitions = filterPartitions(allPartitions, essentialOnly);
                    if (partitions.isEmpty()) {
                        appendLog(getString(R.string.err_empty_parts));
                        updateStatus(getString(R.string.status_no_parts));
                        finishProcess();
                        return;
                    }

                    appendLog("Selected: " + partitions.size() + " / " + allPartitions.size());

                    String timestamp = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date());
                    File outRoot = new File(outDirPath);
                    if (!outRoot.exists() && !outRoot.mkdirs()) {
                        runRootCommand("mkdir -p \"" + outDirPath + "\" && chmod 777 \"" + outDirPath + "\"");
                    }
                    File sessionDir = new File(outDirPath, "dump_" + Build.DEVICE + "_" + timestamp);
                    if (!sessionDir.exists() && !sessionDir.mkdirs()) {
                        runRootCommand("mkdir -p \"" + sessionDir.getAbsolutePath() + "\" && chmod 777 \"" + sessionDir.getAbsolutePath() + "\"");
                    }
                    runRootCommand("chmod 777 \"" + outDirPath + "\" \"" + sessionDir.getAbsolutePath() + "\" 2>/dev/null || true");

                    writeDeviceMetadata(sessionDir, partsDir, partitions.size());

                    dumpExecutor = Executors.newFixedThreadPool(finalThreads);
                    List<Future<?>> futures = new ArrayList<Future<?>>();
                    final int total = partitions.size();
                    final int[] completed = new int[]{0};

                    for (final String partName : partitions) {
                        Future<?> f = dumpExecutor.submit(new Runnable() {
                            @Override
                            public void run() {
                                String sourcePath = partsDir + "/" + partName;
                                File outImg = new File(sessionDir, partName + ".img");
                                String cmd = "dd if=\"" + sourcePath + "\" of=\"" + outImg.getAbsolutePath() + "\" bs=8M 2>/dev/null || dd if=\"" + sourcePath + "\" of=\"" + outImg.getAbsolutePath() + "\" bs=4M";
                                runRootCommand(cmd);
                                runRootCommand("chmod 666 \"" + outImg.getAbsolutePath() + "\"");

                                synchronized (completed) {
                                    completed[0]++;
                                    final int done = completed[0];
                                    runOnUiThread(new Runnable() {
                                        @Override
                                        public void run() {
                                            progressBar.setIndeterminate(false);
                                            progressBar.setMax(total);
                                            progressBar.setProgress(done);
                                            tvStatus.setText(getString(R.string.status_dumping_progress, done, total));
                                        }
                                    });
                                }
                                appendLog("Dumped: " + partName + ".img");
                            }
                        });
                        futures.add(f);
                    }

                    for (Future<?> f : futures) {
                        f.get();
                    }

                    if (createZip) {
                        updateStatus(getString(R.string.status_creating_zip));
                        File targetZip = new File(outDirPath, sessionDir.getName() + ".zip");
                        File stagedZip = new File(getCacheDir(), sessionDir.getName() + ".zip");
                        createZipArchive(sessionDir, stagedZip, turboStore);
                        String moveCmd = "cp \"" + stagedZip.getAbsolutePath() + "\" \"" + targetZip.getAbsolutePath() + "\" && chmod 666 \"" + targetZip.getAbsolutePath() + "\" && rm -f \"" + stagedZip.getAbsolutePath() + "\"";
                        String moveRes = runRootCommand(moveCmd);
                        if (!targetZip.exists() || targetZip.length() == 0) {
                            if (moveRes == null && !targetZip.exists()) {
                                throw new IOException("Failed to write ZIP to: " + targetZip.getAbsolutePath());
                            }
                        }
                        appendLog("ZIP: " + targetZip.getAbsolutePath());
                    }

                    if (!isProUnlocked()) {
                        incrementDumpCount();
                    }

                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            refreshLicenseUi();
                        }
                    });

                    updateStatus(getString(R.string.status_completed));
                    appendLog(getString(R.string.log_all_done));
                } catch (Exception e) {
                    appendLog("Exception: " + e.getMessage());
                    updateStatus(getString(R.string.status_failed));
                } finally {
                    if (dumpExecutor != null) {
                        dumpExecutor.shutdownNow();
                    }
                    finishProcess();
                }
            }
        }).start();
    }

    private List<String> filterPartitions(List<String> allPartitions, boolean essentialOnly) {
        List<String> filtered = new ArrayList<String>();
        for (String name : allPartitions) {
            String lower = name.toLowerCase(Locale.US);
            if (EXCLUDED_PARTITIONS.contains(lower) || (lower.startsWith("sd") && lower.length() <= 4) || lower.startsWith("mmcblk")) {
                appendLog("Skipped: " + name);
                continue;
            }
            if (essentialOnly) {
                if (isEssentialPartition(lower)) {
                    filtered.add(name);
                } else {
                    appendLog("Skipped non-essential: " + name);
                }
            } else {
                filtered.add(name);
            }
        }
        return filtered;
    }

    private boolean isEssentialPartition(String lowerName) {
        String baseName = lowerName;
        if (baseName.endsWith("_a") || baseName.endsWith("_b")) {
            baseName = baseName.substring(0, baseName.length() - 2);
        }
        if (ESSENTIAL_PREFIXES.contains(baseName)) {
            return true;
        }
        for (String prefix : ESSENTIAL_PREFIXES) {
            if (baseName.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }

    private String findPartitionsDirectory() {
        String[] candidates = new String[]{
                "/dev/block/by-name",
                "/dev/block/bootdevice/by-name",
                "/dev/block/platform/soc/by-name"
        };
        for (String path : candidates) {
            String check = runRootCommand("[ -d \"" + path + "\" ] && ls -L \"" + path + "\" | head -n 1");
            if (check != null && !check.trim().isEmpty()) {
                return path;
            }
        }
        return null;
    }

    private List<String> listPartitions(String partsDir) {
        List<String> result = new ArrayList<String>();
        String rawList = runRootCommand("ls -L \"" + partsDir + "\"");
        if (rawList == null || rawList.trim().isEmpty()) {
            return result;
        }
        String[] lines = rawList.split("\\r?\\n");
        for (String line : lines) {
            String trimmed = line.trim();
            if (!trimmed.isEmpty()) {
                result.add(trimmed);
            }
        }
        return result;
    }

    private void writeDeviceMetadata(File sessionDir, String partsDir, int partCount) {
        File metaFile = new File(sessionDir, "device_info.txt");
        StringBuilder metaBuilder = new StringBuilder();
        metaBuilder.append("Manufacturer: ").append(Build.MANUFACTURER).append("\n");
        metaBuilder.append("Brand: ").append(Build.BRAND).append("\n");
        metaBuilder.append("Model: ").append(Build.MODEL).append("\n");
        metaBuilder.append("Device: ").append(Build.DEVICE).append("\n");
        metaBuilder.append("Android Release: ").append(Build.VERSION.RELEASE).append("\n");
        metaBuilder.append("SDK Int: ").append(Build.VERSION.SDK_INT).append("\n");
        metaBuilder.append("Partitions Dir: ").append(partsDir).append("\n");
        metaBuilder.append("Partition Count: ").append(partCount).append("\n");

        FileOutputStream fos = null;
        try {
            fos = new FileOutputStream(metaFile);
            fos.write(metaBuilder.toString().getBytes(StandardCharsets.UTF_8));
            fos.flush();
        } catch (IOException ignored) {
        } finally {
            if (fos != null) {
                try {
                    fos.close();
                } catch (IOException ignored) {
                }
            }
        }
    }

    private void createZipArchive(File sourceFolder, File zipFile, boolean storeOnly) throws IOException {
        File[] files = sourceFolder.listFiles();
        if (files == null) return;
        ZipOutputStream zos = null;
        try {
            zos = new ZipOutputStream(new BufferedOutputStream(new FileOutputStream(zipFile)));
            zos.setLevel(storeOnly ? 0 : 6);
            byte[] buffer = new byte[65536];
            for (File f : files) {
                if (f.isFile()) {
                    ZipEntry entry = new ZipEntry(f.getName());
                    zos.putNextEntry(entry);
                    BufferedInputStream bis = null;
                    try {
                        bis = new BufferedInputStream(new FileInputStream(f), 65536);
                        int read;
                        while ((read = bis.read(buffer)) != -1) {
                            zos.write(buffer, 0, read);
                        }
                    } finally {
                        if (bis != null) bis.close();
                    }
                    zos.closeEntry();
                }
            }
            zos.finish();
            zos.flush();
        } finally {
            if (zos != null) {
                try {
                    zos.close();
                } catch (IOException ignored) {
                }
            }
        }
    }

    private String runRootCommand(String command) {
        Process process = null;
        DataOutputStream os = null;
        BufferedReader reader = null;
        StringBuilder output = new StringBuilder();
        try {
            process = Runtime.getRuntime().exec("su");
            os = new DataOutputStream(process.getOutputStream());
            os.writeBytes(command + "\n");
            os.writeBytes("exit\n");
            os.flush();

            reader = new BufferedReader(new InputStreamReader(process.getInputStream()));
            String line;
            while ((line = reader.readLine()) != null) {
                output.append(line).append("\n");
            }
            process.waitFor();
            return output.toString().trim();
        } catch (Exception e) {
            return null;
        } finally {
            if (reader != null) try { reader.close(); } catch (IOException ignored) {}
            if (os != null) try { os.close(); } catch (IOException ignored) {}
            if (process != null) process.destroy();
        }
    }

    private void updateStatus(final String status) {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                tvStatus.setText(status);
            }
        });
    }

    private void appendLog(final String text) {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                tvLog.append(text + "\n");
            }
        });
    }

    private void setUiRunning(final boolean running) {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                btnStartDump.setEnabled(!running);
                etOutputDir.setEnabled(!running);
                etThreads.setEnabled(!running);
                cbEssentialOnly.setEnabled(!running);
                cbTurboStore.setEnabled(!running);
                cbCreateZip.setEnabled(!running);
                progressBar.setIndeterminate(running);
            }
        });
    }

    private void finishProcess() {
        isRunning = false;
        setUiRunning(false);
    }
}