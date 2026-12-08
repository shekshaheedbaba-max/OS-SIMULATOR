package com.os;

import com.os.telemetry.TelemetryService;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.geometry.Insets;
import javafx.geometry.Orientation;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.chart.*;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import javafx.scene.shape.Rectangle;
import javafx.stage.FileChooser;
import javafx.stage.Stage;

import java.io.File;
import java.io.FileWriter;
import java.io.PrintWriter;
import java.lang.management.ManagementFactory;
import java.lang.management.ThreadInfo;
import java.lang.management.ThreadMXBean;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;

public class SimulatorApp extends Application {

    // Classic Clean Light UI Palette
    private static final String BG_CANVAS = "-fx-background-color: #F8FAFC;";
    private static final String CARD_STYLE = "-fx-background-color: #FFFFFF; -fx-background-radius: 8; -fx-border-color: #E2E8F0; -fx-border-radius: 8; -fx-padding: 16;";
    private static final String HEADER_TEXT = "-fx-text-fill: #0F172A; -fx-font-size: 16px; -fx-font-weight: bold;";
    private static final String SUB_TEXT = "-fx-text-fill: #475569; -fx-font-size: 12px;";
    private static final String BTN_PRIMARY = "-fx-background-color: #2563EB; -fx-text-fill: #FFFFFF; -fx-font-weight: bold; -fx-background-radius: 6; -fx-padding: 7 14; -fx-cursor: hand;";
    private static final String BTN_SUCCESS = "-fx-background-color: #0D9488; -fx-text-fill: #FFFFFF; -fx-font-weight: bold; -fx-background-radius: 6; -fx-padding: 7 14; -fx-cursor: hand;";
    private static final String BTN_SECONDARY = "-fx-background-color: #F1F5F9; -fx-text-fill: #1E293B; -fx-font-weight: bold; -fx-border-color: #CBD5E1; -fx-border-radius: 6; -fx-background-radius: 6; -fx-padding: 7 14; -fx-cursor: hand;";
    private static final String BTN_DANGER = "-fx-background-color: #DC2626; -fx-text-fill: #FFFFFF; -fx-font-weight: bold; -fx-background-radius: 6; -fx-padding: 7 14; -fx-cursor: hand;";

    private final BorderPane root = new BorderPane();
    private Stage primaryStage;

    // Telemetry state
    private final TelemetryService telemetryService = new TelemetryService();
    private ScheduledExecutorService telemetryExecutor;
    private final ObservableList<TelemetryService.LiveProcessMetric> liveProcessList = FXCollections.observableArrayList();
    private volatile TelemetryService.SystemSnapshot latestSnapshot;

    private final Label cpuKpiLabel = new Label("0.0%");
    private final Label ramKpiLabel = new Label("0.0 / 0.0 GB");
    private final Label procCountKpiLabel = new Label("0");
    private final Label coresKpiLabel = new Label(String.valueOf(Runtime.getRuntime().availableProcessors()));

    private final XYChart.Series<String, Number> cpuTrendSeries = new XYChart.Series<>();
    private final XYChart.Series<String, Number> ramTrendSeries = new XYChart.Series<>();
    private int tickCounter = 0;

    // CPU Scheduler state
    private final ObservableList<OSProcess> schedulerProcesses = FXCollections.observableArrayList();
    private final TableView<OSProcess> schedulerTable = new TableView<>();
    private final HBox ganttChartBox = new HBox(2);
    private final ComboBox<String> algoSelector = new ComboBox<>();
    private final TextField tqInput = new TextField("2");
    private final Label schedulerSummaryLabel = new Label("Add processes manually or import live Windows processes to run benchmarks.");
    private BarChart<String, Number> benchmarkChart;

    // Navigation buttons
    private Button navTelemetryBtn;
    private Button navSchedulerBtn;
    private Button navMemoryBtn;
    private Button navDeadlockBtn;

    // Deadlock demo thread cleanup references
    private Thread demoThreadA;
    private Thread demoThreadB;

    @Override
    public void start(Stage stage) {
        this.primaryStage = stage;

        VBox sidebar = buildSidebar();
        root.setLeft(sidebar);
        root.setStyle(BG_CANVAS);

        // Pre-populate default sample processes for instant testing
        schedulerProcesses.addAll(
                new OSProcess("P1", 0, 5),
                new OSProcess("P2", 1, 3),
                new OSProcess("P3", 2, 8),
                new OSProcess("P4", 3, 6)
        );

        setActiveTab(navTelemetryBtn, buildTelemetryView());
        startTelemetryPolling();

        Scene scene = new Scene(root, 1280, 800);
        stage.setTitle("SystemPulse OS — Real-Time Telemetry & Kernel Simulator");
        stage.setScene(scene);
        stage.show();
    }

    @Override
    public void stop() {
        if (telemetryExecutor != null && !telemetryExecutor.isShutdown()) {
            telemetryExecutor.shutdownNow();
        }
        if (demoThreadA != null) demoThreadA.interrupt();
        if (demoThreadB != null) demoThreadB.interrupt();
    }

    private VBox buildSidebar() {
        VBox sidebar = new VBox(10);
        sidebar.setPadding(new Insets(22, 16, 22, 16));
        sidebar.setPrefWidth(250);
        sidebar.setStyle("-fx-background-color: #FFFFFF; -fx-border-color: #E2E8F0; -fx-border-width: 0 1 0 0;");

        Label appTitle = new Label("SystemPulse OS");
        appTitle.setStyle("-fx-text-fill: #0F172A; -fx-font-size: 20px; -fx-font-weight: bold;");

        Label appSub = new Label("Windows Telemetry & Kernel Lab");
        appSub.setStyle("-fx-text-fill: #64748B; -fx-font-size: 12px;");

        Label liveBadge = new Label("● LIVE WINDOWS TELEMETRY");
        liveBadge.setStyle("-fx-background-color: #ECFDF5; -fx-text-fill: #059669; -fx-font-size: 11px; -fx-font-weight: bold; -fx-padding: 5 10; -fx-background-radius: 12; -fx-border-color: #A7F3D0; -fx-border-radius: 12;");

        Separator sep = new Separator();
        sep.setPadding(new Insets(6, 0, 6, 0));

        navTelemetryBtn = createNavButton("Live System Monitor");
        navSchedulerBtn = createNavButton("CPU Scheduler & Benchmark");
        navMemoryBtn = createNavButton("Memory & Page Faults");
        navDeadlockBtn = createNavButton("Deadlock & Thread Auditor");

        navTelemetryBtn.setOnAction(e -> setActiveTab(navTelemetryBtn, buildTelemetryView()));
        navSchedulerBtn.setOnAction(e -> setActiveTab(navSchedulerBtn, buildSchedulerView()));
        navMemoryBtn.setOnAction(e -> setActiveTab(navMemoryBtn, buildMemoryView()));
        navDeadlockBtn.setOnAction(e -> setActiveTab(navDeadlockBtn, buildDeadlockView()));

        Region spacer = new Region();
        VBox.setVgrow(spacer, Priority.ALWAYS);

        Label footerNote = new Label("JDK 21 • JavaFX • OSHI Telemetry");
        footerNote.setStyle("-fx-text-fill: #94A3B8; -fx-font-size: 11px;");

        sidebar.getChildren().addAll(
                appTitle, appSub, liveBadge, sep,
                navTelemetryBtn, navSchedulerBtn, navMemoryBtn, navDeadlockBtn,
                spacer, footerNote
        );
        return sidebar;
    }

    private Button createNavButton(String label) {
        Button btn = new Button(label);
        btn.setPrefWidth(218);
        btn.setAlignment(Pos.CENTER_LEFT);
        btn.setStyle("-fx-background-color: transparent; -fx-text-fill: #334155; -fx-font-size: 13px; -fx-font-weight: bold; -fx-padding: 10 14; -fx-background-radius: 6; -fx-cursor: hand;");
        return btn;
    }

    private void setActiveTab(Button activeBtn, Region view) {
        List<Button> all = List.of(navTelemetryBtn, navSchedulerBtn, navMemoryBtn, navDeadlockBtn);
        for (Button b : all) {
            b.setStyle("-fx-background-color: transparent; -fx-text-fill: #334155; -fx-font-size: 13px; -fx-font-weight: bold; -fx-padding: 10 14; -fx-background-radius: 6; -fx-cursor: hand;");
        }
        activeBtn.setStyle("-fx-background-color: #EFF6FF; -fx-text-fill: #2563EB; -fx-font-size: 13px; -fx-font-weight: bold; -fx-padding: 10 14; -fx-background-radius: 6; -fx-cursor: hand;");
        root.setCenter(view);
    }

    // =========================================================================
    // TAB 1: LIVE WINDOWS SYSTEM MONITOR
    // =========================================================================
    @SuppressWarnings("unchecked")
    private ScrollPane buildTelemetryView() {
        VBox container = new VBox(18);
        container.setPadding(new Insets(24));
        container.setStyle(BG_CANVAS);

        HBox topBar = new HBox(12);
        topBar.setAlignment(Pos.CENTER_LEFT);
        VBox titleBox = new VBox(2);
        Label title = new Label("Live Windows System Telemetry");
        title.setStyle("-fx-text-fill: #0F172A; -fx-font-size: 20px; -fx-font-weight: bold;");
        Label subtitle = new Label("Real-time hardware utilization and active OS process table polled via OSHI");
        subtitle.setStyle(SUB_TEXT);
        titleBox.getChildren().addAll(title, subtitle);

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        Button exportCsvBtn = new Button("Export Snapshot CSV");
        exportCsvBtn.setStyle(BTN_SUCCESS);
        exportCsvBtn.setOnAction(e -> exportLiveTelemetryCSV());

        Button sendToSchedulerBtn = new Button("Benchmark Top Processes →");
        sendToSchedulerBtn.setStyle(BTN_PRIMARY);
        sendToSchedulerBtn.setOnAction(e -> {
            importLiveProcessesToScheduler();
            setActiveTab(navSchedulerBtn, buildSchedulerView());
        });

        topBar.getChildren().addAll(titleBox, spacer, exportCsvBtn, sendToSchedulerBtn);

        // KPI Cards Row
        HBox kpiRow = new HBox(14);
        kpiRow.getChildren().addAll(
                buildKpiCard("TOTAL CPU LOAD", cpuKpiLabel, "#2563EB"),
                buildKpiCard("PHYSICAL RAM USED", ramKpiLabel, "#0D9488"),
                buildKpiCard("TRACKED TOP PROCESSES", procCountKpiLabel, "#7C3AED"),
                buildKpiCard("LOGICAL CPU CORES", coresKpiLabel, "#D97706")
        );

        // Live Resource Utilization Chart
        VBox chartCard = new VBox(10);
        chartCard.setStyle(CARD_STYLE);
        Label chartTitle = new Label("Real-Time CPU & Memory Utilization (%)");
        chartTitle.setStyle(HEADER_TEXT);

        CategoryAxis xAxis = new CategoryAxis();
        xAxis.setLabel("Sample Time");
        NumberAxis yAxis = new NumberAxis(0, 100, 20);
        yAxis.setLabel("Utilization (%)");

        LineChart<String, Number> liveChart = new LineChart<>(xAxis, yAxis);
        liveChart.setAnimated(false);
        liveChart.setCreateSymbols(false);
        liveChart.setPrefHeight(220);

        cpuTrendSeries.setName("CPU Load (%)");
        ramTrendSeries.setName("RAM Usage (%)");
        liveChart.getData().setAll(cpuTrendSeries, ramTrendSeries);
        chartCard.getChildren().addAll(chartTitle, liveChart);

        // Live Process Table Card
        VBox tableCard = new VBox(10);
        tableCard.setStyle(CARD_STYLE);
        Label tableTitle = new Label("Active Windows Processes (Sorted by CPU Usage)");
        tableTitle.setStyle(HEADER_TEXT);

        TableView<TelemetryService.LiveProcessMetric> procTable = new TableView<>(liveProcessList);
        procTable.setPrefHeight(290);
        procTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);

        TableColumn<TelemetryService.LiveProcessMetric, Integer> colPid = new TableColumn<>("PID");
        colPid.setCellValueFactory(d -> new SimpleObjectProperty<>(d.getValue().pid()));

        TableColumn<TelemetryService.LiveProcessMetric, String> colName = new TableColumn<>("Process Name");
        colName.setCellValueFactory(d -> new SimpleStringProperty(d.getValue().name()));

        TableColumn<TelemetryService.LiveProcessMetric, String> colCpu = new TableColumn<>("CPU (%)");
        colCpu.setCellValueFactory(d -> new SimpleStringProperty(String.format("%.2f%%", d.getValue().cpuPercent())));

        TableColumn<TelemetryService.LiveProcessMetric, String> colMem = new TableColumn<>("RSS Memory (MB)");
        colMem.setCellValueFactory(d -> new SimpleStringProperty(String.format("%.1f MB", d.getValue().memoryMb())));

        TableColumn<TelemetryService.LiveProcessMetric, Integer> colThreads = new TableColumn<>("Threads");
        colThreads.setCellValueFactory(d -> new SimpleObjectProperty<>(d.getValue().threads()));

        TableColumn<TelemetryService.LiveProcessMetric, Long> colBurst = new TableColumn<>("Cumulative CPU Time (ms)");
        colBurst.setCellValueFactory(d -> new SimpleObjectProperty<>(d.getValue().cpuBurstMs()));

        procTable.getColumns().addAll(colPid, colName, colCpu, colMem, colThreads, colBurst);
        tableCard.getChildren().addAll(tableTitle, procTable);

        container.getChildren().addAll(topBar, kpiRow, chartCard, tableCard);

        ScrollPane scroll = new ScrollPane(container);
        scroll.setFitToWidth(true);
        scroll.setStyle("-fx-background-color: #F8FAFC; -fx-border-color: transparent;");
        return scroll;
    }

    private VBox buildKpiCard(String title, Label valueLabel, String accentHex) {
        VBox card = new VBox(6);
        card.setStyle(CARD_STYLE);
        HBox.setHgrow(card, Priority.ALWAYS);

        Label titleLbl = new Label(title);
        titleLbl.setStyle("-fx-text-fill: #64748B; -fx-font-size: 11px; -fx-font-weight: bold;");

        valueLabel.setStyle("-fx-text-fill: " + accentHex + "; -fx-font-size: 22px; -fx-font-weight: bold;");
        card.getChildren().addAll(titleLbl, valueLabel);
        return card;
    }

    private void startTelemetryPolling() {
        telemetryExecutor = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "OSHI-Telemetry-Poller");
            t.setDaemon(true);
            return t;
        });

        telemetryExecutor.scheduleAtFixedRate(() -> {
            try {
                TelemetryService.SystemSnapshot snap = telemetryService.pollSnapshot(15);
                latestSnapshot = snap;
                Platform.runLater(() -> {
                    cpuKpiLabel.setText(String.format("%.1f%%", snap.totalCpuPercent()));
                    double ramPct = snap.totalMemoryGb() > 0 ? (snap.usedMemoryGb() / snap.totalMemoryGb()) * 100.0 : 0.0;
                    ramKpiLabel.setText(String.format("%.1f / %.1f GB (%.0f%%)", snap.usedMemoryGb(), snap.totalMemoryGb(), ramPct));
                    procCountKpiLabel.setText(String.valueOf(snap.topProcesses().size()));

                    liveProcessList.setAll(snap.topProcesses());

                    String ts = LocalDateTime.now().format(DateTimeFormatter.ofPattern("HH:mm:ss"));
                    cpuTrendSeries.getData().add(new XYChart.Data<>(ts, Math.min(100.0, snap.totalCpuPercent())));
                    ramTrendSeries.getData().add(new XYChart.Data<>(ts, Math.min(100.0, ramPct)));
                    tickCounter++;
                    if (tickCounter > 25) {
                        cpuTrendSeries.getData().remove(0);
                        ramTrendSeries.getData().remove(0);
                    }
                });
            } catch (Exception ignored) {
            }
        }, 0, 1500, TimeUnit.MILLISECONDS);
    }

    // =========================================================================
    // TAB 2: CPU SCHEDULER & LIVE WORKLOAD BENCHMARK
    // =========================================================================
    @SuppressWarnings("unchecked")
    private ScrollPane buildSchedulerView() {
        VBox container = new VBox(18);
        container.setPadding(new Insets(24));
        container.setStyle(BG_CANVAS);

        HBox topBar = new HBox(12);
        topBar.setAlignment(Pos.CENTER_LEFT);
        VBox titleBox = new VBox(2);
        Label title = new Label("CPU Scheduling & Live Workload Benchmark");
        title.setStyle("-fx-text-fill: #0F172A; -fx-font-size: 20px; -fx-font-weight: bold;");
        Label subtitle = new Label("Simulate FCFS, SJF, and Round Robin on manual workloads or real captured Windows processes");
        subtitle.setStyle(SUB_TEXT);
        titleBox.getChildren().addAll(title, subtitle);

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        Button importLiveBtn = new Button("Import Live Windows Processes");
        importLiveBtn.setStyle(BTN_SUCCESS);
        importLiveBtn.setOnAction(e -> {
            importLiveProcessesToScheduler();
            runCPUSimulation();
        });

        Button exportSchedBtn = new Button("Export Benchmark CSV");
        exportSchedBtn.setStyle(BTN_SECONDARY);
        exportSchedBtn.setOnAction(e -> exportSchedulerCSV());

        topBar.getChildren().addAll(titleBox, spacer, importLiveBtn, exportSchedBtn);

        // Input Controls Card
        VBox controlCard = new VBox(12);
        controlCard.setStyle(CARD_STYLE);

        HBox inputRow = new HBox(8);
        inputRow.setAlignment(Pos.CENTER_LEFT);

        TextField pidInput = new TextField();
        pidInput.setPromptText("PID (e.g. P5)");
        pidInput.setPrefWidth(95);

        TextField arrInput = new TextField();
        arrInput.setPromptText("Arrival");
        arrInput.setPrefWidth(68);

        TextField burstInput = new TextField();
        burstInput.setPromptText("Burst");
        burstInput.setPrefWidth(68);

        Button addBtn = new Button("+ Add");
        addBtn.setStyle(BTN_SECONDARY);
        addBtn.setOnAction(e -> {
            try {
                String pid = pidInput.getText().trim();
                int arr = Integer.parseInt(arrInput.getText().trim());
                int burst = Integer.parseInt(burstInput.getText().trim());
                if (!pid.isEmpty() && burst > 0 && arr >= 0) {
                    schedulerProcesses.add(new OSProcess(pid, arr, burst));
                    pidInput.clear();
                    arrInput.clear();
                    burstInput.clear();
                    schedulerSummaryLabel.setText("Added process " + pid + " (Arrival=" + arr + ", Burst=" + burst + ").");
                }
            } catch (Exception ex) {
                schedulerSummaryLabel.setText("Enter valid PID text, Arrival (>= 0), and Burst (> 0).");
            }
        });

        // Keyboard navigation: Enter moves PID -> Arrival -> Burst -> Add & focus PID
        pidInput.setOnAction(e -> arrInput.requestFocus());
        arrInput.setOnAction(e -> burstInput.requestFocus());
        burstInput.setOnAction(e -> {
            addBtn.fire();
            pidInput.requestFocus();
        });

        Separator vSep = new Separator(Orientation.VERTICAL);

        algoSelector.getItems().setAll("FCFS", "SJF", "Round Robin");
        if (algoSelector.getValue() == null) algoSelector.setValue("FCFS");

        tqInput.setPromptText("TQ");
        tqInput.setPrefWidth(55);

        Button simBtn = new Button("Run & Compare");
        simBtn.setStyle(BTN_PRIMARY);
        simBtn.setOnAction(e -> runCPUSimulation());

        Button removeBtn = new Button("Remove Selected");
        removeBtn.setStyle(BTN_SECONDARY);
        removeBtn.setOnAction(e -> {
            OSProcess selected = schedulerTable.getSelectionModel().getSelectedItem();
            if (selected != null) {
                schedulerProcesses.remove(selected);
                if (!schedulerProcesses.isEmpty()) {
                    runCPUSimulation();
                } else {
                    ganttChartBox.getChildren().clear();
                    if (benchmarkChart != null) benchmarkChart.getData().clear();
                    schedulerSummaryLabel.setText("Queue cleared. Add processes or import live Windows tasks.");
                }
            }
        });

        Button clearBtn = new Button("Clear");
        clearBtn.setStyle(BTN_SECONDARY);
        clearBtn.setOnAction(e -> {
            schedulerProcesses.clear();
            ganttChartBox.getChildren().clear();
            if (benchmarkChart != null) benchmarkChart.getData().clear();
            schedulerSummaryLabel.setText("Queue cleared. Add processes or import live Windows tasks.");
        });

        inputRow.getChildren().addAll(
                new Label("Process:"), pidInput, arrInput, burstInput, addBtn,
                vSep,
                new Label("Algo:"), algoSelector, new Label("TQ:"), tqInput,
                simBtn, removeBtn, clearBtn
        );

        schedulerSummaryLabel.setStyle("-fx-text-fill: #2563EB; -fx-font-weight: bold; -fx-font-size: 13px;");
        controlCard.getChildren().addAll(inputRow, schedulerSummaryLabel);

        // Gantt Chart Card
        VBox ganttCard = new VBox(10);
        ganttCard.setStyle(CARD_STYLE);
        Label ganttTitle = new Label("Execution Timeline (Gantt Chart)");
        ganttTitle.setStyle(HEADER_TEXT);

        ganttChartBox.setMinHeight(56);
        ganttChartBox.setAlignment(Pos.CENTER_LEFT);
        ScrollPane ganttScroll = new ScrollPane(ganttChartBox);
        ganttScroll.setFitToHeight(true);
        ganttScroll.setStyle("-fx-background-color: transparent; -fx-background: #FFFFFF; -fx-border-color: #E2E8F0; -fx-border-radius: 6;");
        ganttCard.getChildren().addAll(ganttTitle, ganttScroll);

        // Split Row: Results Table + Algorithm Comparison BarChart
        HBox splitRow = new HBox(16);

        VBox tableCard = new VBox(10);
        tableCard.setStyle(CARD_STYLE);
        HBox.setHgrow(tableCard, Priority.ALWAYS);
        Label tableTitle = new Label("Process Scheduling Metrics");
        tableTitle.setStyle(HEADER_TEXT);

        if (schedulerTable.getColumns().isEmpty()) setupSchedulerTable();
        schedulerTable.setItems(schedulerProcesses);
        schedulerTable.setPrefHeight(260);
        tableCard.getChildren().addAll(tableTitle, schedulerTable);

        VBox compareCard = new VBox(10);
        compareCard.setStyle(CARD_STYLE);
        compareCard.setPrefWidth(460);
        Label compareTitle = new Label("Multi-Algorithm Benchmark (Lower is Better)");
        compareTitle.setStyle(HEADER_TEXT);

        CategoryAxis bxAxis = new CategoryAxis();
        NumberAxis byAxis = new NumberAxis();
        byAxis.setLabel("Time Units");
        benchmarkChart = new BarChart<>(bxAxis, byAxis);
        benchmarkChart.setAnimated(false);
        benchmarkChart.setPrefHeight(260);
        compareCard.getChildren().addAll(compareTitle, benchmarkChart);

        splitRow.getChildren().addAll(tableCard, compareCard);
        container.getChildren().addAll(topBar, controlCard, ganttCard, splitRow);

        runCPUSimulation();

        ScrollPane scroll = new ScrollPane(container);
        scroll.setFitToWidth(true);
        scroll.setStyle("-fx-background-color: #F8FAFC; -fx-border-color: transparent;");
        return scroll;
    }

    private void importLiveProcessesToScheduler() {
        TelemetryService.SystemSnapshot snap = latestSnapshot;
        if (snap == null) {
            snap = telemetryService.pollSnapshot(10);
        }
        schedulerProcesses.clear();
        List<TelemetryService.LiveProcessMetric> top = snap.topProcesses();
        int count = Math.min(8, top.size());
        for (int i = 0; i < count; i++) {
            TelemetryService.LiveProcessMetric m = top.get(i);
            int normalizedBurst = Math.max(1, Math.min(15, (int) Math.round(Math.log1p(m.cpuBurstMs()) + m.cpuPercent() / 5.0)));
            String label = m.name().replace(".exe", "") + " (" + m.pid() + ")";
            schedulerProcesses.add(new OSProcess(label, i, normalizedBurst));
        }
        schedulerSummaryLabel.setText("Imported " + count + " live Windows processes with normalized CPU burst durations.");
    }

    @SuppressWarnings("unchecked")
    private void runCPUSimulation() {
        if (schedulerProcesses.isEmpty()) return;

        String algo = algoSelector.getValue();
        int tq = 2;
        try {
            tq = Math.max(1, Integer.parseInt(tqInput.getText().trim()));
        } catch (Exception ignored) {
        }

        List<OSAlgorithms.GanttRecord> ganttSequence;
        if ("FCFS".equals(algo)) {
            ganttSequence = OSAlgorithms.calculateFCFS(schedulerProcesses);
        } else if ("SJF".equals(algo)) {
            ganttSequence = OSAlgorithms.calculateSJF(schedulerProcesses);
        } else {
            ganttSequence = OSAlgorithms.calculateRR(schedulerProcesses, tq);
        }

        schedulerTable.refresh();
        ganttChartBox.getChildren().clear();

        Map<String, String> colorMap = new HashMap<>();
        String[] palette = {"#2563EB", "#0D9488", "#7C3AED", "#D97706", "#DB2777", "#059669", "#4F46E5", "#EA580C"};
        int colorIdx = 0;
        int timelineCursor = 0;

        for (OSAlgorithms.GanttRecord record : ganttSequence) {
            VBox cell = new VBox(3);
            cell.setAlignment(Pos.CENTER);

            double width = Math.max(record.duration * 28, 54);
            Rectangle rect = new Rectangle(width, 42);
            rect.setArcWidth(6);
            rect.setArcHeight(6);

            StackPane block = new StackPane();
            if ("IDLE".equals(record.pid)) {
                rect.setFill(Color.web("#E2E8F0"));
                Label lbl = new Label("IDLE");
                lbl.setStyle("-fx-text-fill: #64748B; -fx-font-size: 11px; -fx-font-weight: bold;");
                block.getChildren().addAll(rect, lbl);
            } else {
                if (!colorMap.containsKey(record.pid)) {
                    colorMap.put(record.pid, palette[colorIdx % palette.length]);
                    colorIdx++;
                }
                rect.setFill(Color.web(colorMap.get(record.pid)));
                Label lbl = new Label(record.pid);
                lbl.setStyle("-fx-text-fill: #FFFFFF; -fx-font-size: 11px; -fx-font-weight: bold;");
                lbl.setMaxWidth(width - 8);
                block.getChildren().addAll(rect, lbl);
            }

            Label timeTick = new Label(timelineCursor + "→" + (timelineCursor + record.duration));
            timeTick.setStyle("-fx-text-fill: #64748B; -fx-font-size: 10px;");
            timelineCursor += record.duration;

            cell.getChildren().addAll(block, timeTick);
            ganttChartBox.getChildren().add(cell);
        }

        List<OSAlgorithms.BenchmarkResult> benchmarks = OSAlgorithms.benchmarkAll(schedulerProcesses, tq);
        if (benchmarkChart != null) {
            benchmarkChart.getData().clear();
            XYChart.Series<String, Number> wtSeries = new XYChart.Series<>();
            wtSeries.setName("Avg Waiting Time");
            XYChart.Series<String, Number> tatSeries = new XYChart.Series<>();
            tatSeries.setName("Avg Turnaround Time");

            for (OSAlgorithms.BenchmarkResult b : benchmarks) {
                wtSeries.getData().add(new XYChart.Data<>(b.algorithm(), b.avgWaitingTime()));
                tatSeries.getData().add(new XYChart.Data<>(b.algorithm(), b.avgTurnaroundTime()));
            }
            benchmarkChart.getData().addAll(wtSeries, tatSeries);
        }

        double avgWt = schedulerProcesses.stream().mapToInt(OSProcess::getWaitingTime).average().orElse(0.0);
        double avgTat = schedulerProcesses.stream().mapToInt(OSProcess::getTurnaroundTime).average().orElse(0.0);
        schedulerSummaryLabel.setText(String.format("%s Active Result — Avg Waiting Time: %.2f | Avg Turnaround Time: %.2f", algo, avgWt, avgTat));
    }

    @SuppressWarnings("unchecked")
    private void setupSchedulerTable() {
        schedulerTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);

        TableColumn<OSProcess, String> colPid = new TableColumn<>("Process / PID");
        colPid.setCellValueFactory(d -> new SimpleStringProperty(d.getValue().getPid()));

        TableColumn<OSProcess, Integer> colArr = new TableColumn<>("Arrival");
        colArr.setCellValueFactory(d -> new SimpleObjectProperty<>(d.getValue().getArrivalTime()));

        TableColumn<OSProcess, Integer> colBurst = new TableColumn<>("Burst");
        colBurst.setCellValueFactory(d -> new SimpleObjectProperty<>(d.getValue().getBurstTime()));

        TableColumn<OSProcess, Integer> colComp = new TableColumn<>("Completion");
        colComp.setCellValueFactory(d -> new SimpleObjectProperty<>(d.getValue().getCompletionTime()));

        TableColumn<OSProcess, Integer> colTat = new TableColumn<>("Turnaround");
        colTat.setCellValueFactory(d -> new SimpleObjectProperty<>(d.getValue().getTurnaroundTime()));

        TableColumn<OSProcess, Integer> colWt = new TableColumn<>("Waiting");
        colWt.setCellValueFactory(d -> new SimpleObjectProperty<>(d.getValue().getWaitingTime()));

        schedulerTable.getColumns().addAll(colPid, colArr, colBurst, colComp, colTat, colWt);
    }

    // =========================================================================
    // TAB 3: MEMORY MANAGEMENT & PAGE FAULT ANALYZER
    // =========================================================================
    @SuppressWarnings("unchecked")
    private ScrollPane buildMemoryView() {
        VBox container = new VBox(18);
        container.setPadding(new Insets(24));
        container.setStyle(BG_CANVAS);

        Label title = new Label("Memory Management & Page Replacement Analyzer");
        title.setStyle("-fx-text-fill: #0F172A; -fx-font-size: 20px; -fx-font-weight: bold;");
        Label subtitle = new Label("Compare FIFO, LRU, and Optimal (OPT) page replacement across frame capacities");
        subtitle.setStyle(SUB_TEXT);

        VBox inputCard = new VBox(12);
        inputCard.setStyle(CARD_STYLE);

        TextField pagesInput = new TextField("7, 0, 1, 2, 0, 3, 0, 4, 2, 3, 0, 3, 2, 1, 2, 0, 1, 7, 0, 1");
        TextField framesInput = new TextField("3");
        framesInput.setPrefWidth(80);

        Button liveTraceBtn = new Button("Generate Trace from Live RAM");
        liveTraceBtn.setStyle(BTN_SUCCESS);
        liveTraceBtn.setOnAction(e -> {
            TelemetryService.SystemSnapshot snap = latestSnapshot != null ? latestSnapshot : telemetryService.pollSnapshot(15);
            StringBuilder sb = new StringBuilder();
            List<TelemetryService.LiveProcessMetric> procs = snap.topProcesses();
            for (int i = 0; i < Math.min(18, procs.size()); i++) {
                int pageBucket = (int) (Math.round(procs.get(i).memoryMb() / 16.0) % 10);
                if (i > 0) sb.append(", ");
                sb.append(pageBucket);
            }
            if (sb.length() > 0) pagesInput.setText(sb.toString());
        });

        HBox actionRow = new HBox(10);
        actionRow.setAlignment(Pos.CENTER_LEFT);
        Button runAllMemBtn = new Button("Analyze FIFO, LRU & Optimal");
        runAllMemBtn.setStyle(BTN_PRIMARY);
        actionRow.getChildren().addAll(new Label("Frame Count:"), framesInput, runAllMemBtn, liveTraceBtn);

        TextArea outputArea = new TextArea();
        outputArea.setEditable(false);
        outputArea.setPrefRowCount(5);
        outputArea.setStyle("-fx-font-family: 'Consolas'; -fx-font-size: 13px;");

        CategoryAxis mxAxis = new CategoryAxis();
        mxAxis.setLabel("Allocated Page Frames");
        NumberAxis myAxis = new NumberAxis();
        myAxis.setLabel("Total Page Faults");

        LineChart<String, Number> faultChart = new LineChart<>(mxAxis, myAxis);
        faultChart.setAnimated(false);
        faultChart.setPrefHeight(280);

        runAllMemBtn.setOnAction(e -> {
            try {
                int frames = Math.max(1, Integer.parseInt(framesInput.getText().trim()));
                int[] pages = Arrays.stream(pagesInput.getText().split(","))
                        .map(String::trim)
                        .filter(s -> !s.isEmpty())
                        .mapToInt(Integer::parseInt)
                        .toArray();

                String report = OSAlgorithms.calculateFIFO(pages, frames) + "\n\n"
                        + OSAlgorithms.calculateLRU(pages, frames) + "\n\n"
                        + OSAlgorithms.calculateOptimal(pages, frames);
                outputArea.setText(report);

                faultChart.getData().clear();
                XYChart.Series<String, Number> fifoSeries = new XYChart.Series<>();
                fifoSeries.setName("FIFO");
                XYChart.Series<String, Number> lruSeries = new XYChart.Series<>();
                lruSeries.setName("LRU");
                XYChart.Series<String, Number> optSeries = new XYChart.Series<>();
                optSeries.setName("Optimal (OPT)");

                for (int f = 2; f <= 7; f++) {
                    String fLabel = f + " Frames";
                    fifoSeries.getData().add(new XYChart.Data<>(fLabel, OSAlgorithms.countFIFOFaults(pages, f)));
                    lruSeries.getData().add(new XYChart.Data<>(fLabel, OSAlgorithms.countLRUFaults(pages, f)));
                    optSeries.getData().add(new XYChart.Data<>(fLabel, OSAlgorithms.countOptimalFaults(pages, f)));
                }
                faultChart.getData().addAll(fifoSeries, lruSeries, optSeries);
            } catch (Exception ex) {
                outputArea.setText("Invalid input: Enter comma-separated integer page numbers and a valid frame count.");
            }
        });

        runAllMemBtn.fire();

        inputCard.getChildren().addAll(
                new Label("Page Reference String (comma-separated):"),
                pagesInput, actionRow, outputArea
        );

        VBox chartCard = new VBox(10);
        chartCard.setStyle(CARD_STYLE);
        Label chartHeader = new Label("Page Fault Sensitivity Curve (2 to 7 Frames — Belady's Anomaly Check)");
        chartHeader.setStyle(HEADER_TEXT);
        chartCard.getChildren().addAll(chartHeader, faultChart);

        container.getChildren().addAll(title, subtitle, inputCard, chartCard);

        ScrollPane scroll = new ScrollPane(container);
        scroll.setFitToWidth(true);
        scroll.setStyle("-fx-background-color: #F8FAFC; -fx-border-color: transparent;");
        return scroll;
    }

    // =========================================================================
    // TAB 4: DEADLOCK AVOIDANCE & LIVE THREAD CONTENTION AUDITOR
    // =========================================================================
    private ScrollPane buildDeadlockView() {
        VBox container = new VBox(18);
        container.setPadding(new Insets(24));
        container.setStyle(BG_CANVAS);

        Label title = new Label("Deadlock Avoidance & Live Thread Contention Auditor");
        title.setStyle("-fx-text-fill: #0F172A; -fx-font-size: 20px; -fx-font-weight: bold;");
        Label subtitle = new Label("Static Banker's Algorithm resource verification + live JVM ThreadMXBean circular-wait detection");
        subtitle.setStyle(SUB_TEXT);

        // Section 1: Banker's Algorithm
        VBox bankerCard = new VBox(12);
        bankerCard.setStyle(CARD_STYLE);
        Label bankerTitle = new Label("1. Banker's Algorithm (Resource Allocation Safety Check)");
        bankerTitle.setStyle(HEADER_TEXT);

        HBox configBox = new HBox(12);
        configBox.setAlignment(Pos.CENTER_LEFT);
        TextField nInput = new TextField("5");
        nInput.setPrefWidth(55);
        TextField mInput = new TextField("3");
        mInput.setPrefWidth(55);
        TextField availInput = new TextField("3 3 2");
        availInput.setPrefWidth(110);
        configBox.getChildren().addAll(
                new Label("Processes:"), nInput,
                new Label("Resources:"), mInput,
                new Label("Available Vector:"), availInput
        );

        HBox matricesBox = new HBox(18);
        TextArea allocInput = new TextArea("0 1 0\n2 0 0\n3 0 2\n2 1 1\n0 0 2");
        allocInput.setPrefRowCount(5);
        allocInput.setPrefColumnCount(18);
        TextArea maxInput = new TextArea("7 5 3\n3 2 2\n9 0 2\n2 2 2\n4 3 3");
        maxInput.setPrefRowCount(5);
        maxInput.setPrefColumnCount(18);
        matricesBox.getChildren().addAll(
                new VBox(4, new Label("Allocation Matrix:"), allocInput),
                new VBox(4, new Label("Maximum Claim Matrix:"), maxInput)
        );

        HBox bankerBtns = new HBox(10);
        Button verifyBtn = new Button("Verify Safe Sequence");
        verifyBtn.setStyle(BTN_PRIMARY);

        Button unsafePresetBtn = new Button("Load Unsafe Deadlock Case");
        unsafePresetBtn.setStyle(BTN_SECONDARY);
        unsafePresetBtn.setOnAction(e -> {
            nInput.setText("3");
            mInput.setText("2");
            availInput.setText("0 0");
            allocInput.setText("1 0\n0 1\n1 1");
            maxInput.setText("2 1\n1 2\n2 2");
        });

        bankerBtns.getChildren().addAll(verifyBtn, unsafePresetBtn);

        TextArea bankerOutput = new TextArea();
        bankerOutput.setEditable(false);
        bankerOutput.setPrefRowCount(3);
        bankerOutput.setStyle("-fx-font-family: 'Consolas'; -fx-font-size: 13px;");

        verifyBtn.setOnAction(e -> {
            try {
                int n = Integer.parseInt(nInput.getText().trim());
                int m = Integer.parseInt(mInput.getText().trim());
                int[] avail = Arrays.stream(availInput.getText().trim().split("\\s+")).mapToInt(Integer::parseInt).toArray();

                int[][] alloc = new int[n][m];
                String[] allocRows = allocInput.getText().trim().split("\n");
                for (int i = 0; i < n; i++) {
                    String[] vals = allocRows[i].trim().split("\\s+");
                    for (int j = 0; j < m; j++) alloc[i][j] = Integer.parseInt(vals[j]);
                }

                int[][] max = new int[n][m];
                String[] maxRows = maxInput.getText().trim().split("\n");
                for (int i = 0; i < n; i++) {
                    String[] vals = maxRows[i].trim().split("\\s+");
                    for (int j = 0; j < m; j++) max[i][j] = Integer.parseInt(vals[j]);
                }

                bankerOutput.setText(OSAlgorithms.calculateBankers(n, m, alloc, max, avail));
            } catch (Exception ex) {
                bankerOutput.setText("Input Format Error: Separate resource numbers with spaces and each process with a new line.");
            }
        });

        bankerCard.getChildren().addAll(bankerTitle, configBox, matricesBox, bankerBtns, bankerOutput);

        // Section 2: Live ThreadMXBean Lock Auditor
        VBox threadCard = new VBox(12);
        threadCard.setStyle(CARD_STYLE);
        Label threadTitle = new Label("2. Live JVM Thread & Lock Contention Auditor (ThreadMXBean)");
        threadTitle.setStyle(HEADER_TEXT);

        TextArea threadOutput = new TextArea();
        threadOutput.setEditable(false);
        threadOutput.setPrefRowCount(5);
        threadOutput.setStyle("-fx-font-family: 'Consolas'; -fx-font-size: 13px;");

        HBox threadBtns = new HBox(10);
        Button scanThreadsBtn = new Button("Scan Active Threads for Deadlocks");
        scanThreadsBtn.setStyle(BTN_SUCCESS);

        Button triggerDeadlockBtn = new Button("Simulate Circular Lock Deadlock");
        triggerDeadlockBtn.setStyle(BTN_DANGER);

        scanThreadsBtn.setOnAction(e -> scanLiveThreads(threadOutput));

        triggerDeadlockBtn.setOnAction(e -> {
            if (demoThreadA != null) demoThreadA.interrupt();
            if (demoThreadB != null) demoThreadB.interrupt();

            ReentrantLock lock1 = new ReentrantLock();
            ReentrantLock lock2 = new ReentrantLock();

            demoThreadA = new Thread(() -> {
                try {
                    lock1.lockInterruptibly();
                    Thread.sleep(100);
                    lock2.lockInterruptibly();
                } catch (InterruptedException ignored) {
                } finally {
                    if (lock2.isHeldByCurrentThread()) lock2.unlock();
                    if (lock1.isHeldByCurrentThread()) lock1.unlock();
                }
            }, "Worker-Alpha-Lock1->Lock2");

            demoThreadB = new Thread(() -> {
                try {
                    lock2.lockInterruptibly();
                    Thread.sleep(100);
                    lock1.lockInterruptibly();
                } catch (InterruptedException ignored) {
                } finally {
                    if (lock1.isHeldByCurrentThread()) lock1.unlock();
                    if (lock2.isHeldByCurrentThread()) lock2.unlock();
                }
            }, "Worker-Beta-Lock2->Lock1");

            demoThreadA.setDaemon(true);
            demoThreadB.setDaemon(true);
            demoThreadA.start();
            demoThreadB.start();

            try { Thread.sleep(180); } catch (InterruptedException ignored) {}
            scanLiveThreads(threadOutput);
        });

        threadBtns.getChildren().addAll(scanThreadsBtn, triggerDeadlockBtn);
        scanLiveThreads(threadOutput);

        threadCard.getChildren().addAll(threadTitle, threadBtns, threadOutput);
        container.getChildren().addAll(title, subtitle, bankerCard, threadCard);

        ScrollPane scroll = new ScrollPane(container);
        scroll.setFitToWidth(true);
        scroll.setStyle("-fx-background-color: #F8FAFC; -fx-border-color: transparent;");
        return scroll;
    }

    private void scanLiveThreads(TextArea output) {
        ThreadMXBean bean = ManagementFactory.getThreadMXBean();
        long[] deadlockedIds = bean.findDeadlockedThreads();
        StringBuilder sb = new StringBuilder();
        sb.append(String.format("Live Thread Count: %d | Peak Threads: %d | Daemon Threads: %d%n",
                bean.getThreadCount(), bean.getPeakThreadCount(), bean.getDaemonThreadCount()));

        if (deadlockedIds == null || deadlockedIds.length == 0) {
            sb.append("Deadlock Audit: HEALTHY — Zero circular monitor or ReentrantLock deadlocks detected.");
        } else {
            sb.append("CRITICAL ALERT: ").append(deadlockedIds.length).append(" DEADLOCKED THREADS DETECTED!\n");
            ThreadInfo[] infos = bean.getThreadInfo(deadlockedIds);
            for (ThreadInfo info : infos) {
                if (info != null) {
                    sb.append(String.format(" -> Thread [%s] (ID=%d) is %s waiting on lock [%s] owned by [%s]%n",
                            info.getThreadName(), info.getThreadId(), info.getThreadState(),
                            info.getLockName(), info.getLockOwnerName()));
                }
            }
        }
        output.setText(sb.toString());
    }

    // =========================================================================
    // CSV DIAGNOSTIC EXPORT HELPERS
    // =========================================================================
    private void exportLiveTelemetryCSV() {
        TelemetryService.SystemSnapshot snap = latestSnapshot;
        if (snap == null) return;

        FileChooser chooser = new FileChooser();
        chooser.setTitle("Save Live System Telemetry CSV");
        chooser.setInitialFileName("os_telemetry_" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss")) + ".csv");
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("CSV Files", "*.csv"));
        File file = chooser.showSaveDialog(primaryStage);
        if (file == null) return;

        try (PrintWriter pw = new PrintWriter(new FileWriter(file))) {
            pw.println("PID,Process_Name,CPU_Percent,RSS_Memory_MB,Threads,Cumulative_CPU_Burst_ms");
            for (TelemetryService.LiveProcessMetric m : snap.topProcesses()) {
                pw.printf("%d,\"%s\",%.2f,%.2f,%d,%d%n",
                        m.pid(), m.name().replace("\"", "\"\""), m.cpuPercent(), m.memoryMb(), m.threads(), m.cpuBurstMs());
            }
        } catch (Exception ignored) {
        }
    }

    private void exportSchedulerCSV() {
        if (schedulerProcesses.isEmpty()) return;

        FileChooser chooser = new FileChooser();
        chooser.setTitle("Save CPU Scheduling Benchmark CSV");
        chooser.setInitialFileName("cpu_benchmark_" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss")) + ".csv");
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("CSV Files", "*.csv"));
        File file = chooser.showSaveDialog(primaryStage);
        if (file == null) return;

        try (PrintWriter pw = new PrintWriter(new FileWriter(file))) {
            pw.println("Process_PID,Arrival_Time,Burst_Time,Completion_Time,Turnaround_Time,Waiting_Time");
            for (OSProcess p : schedulerProcesses) {
                pw.printf("\"%s\",%d,%d,%d,%d,%d%n",
                        p.getPid().replace("\"", "\"\""), p.getArrivalTime(), p.getBurstTime(),
                        p.getCompletionTime(), p.getTurnaroundTime(), p.getWaitingTime());
            }
        } catch (Exception ignored) {
        }
    }

    public static void main(String[] args) {
        launch(args);
    }
}