# SystemPulse OS - Real-Time Windows Telemetry & Kernel Simulator

A Java 21 + JavaFX desktop telemetry and benchmarking suite bridging OS kernel algorithms with live Windows hardware and process metrics via OSHI.

## Core Modules
- **Live System Monitor:** Polls real-time Windows CPU load, RAM usage, active processes, and exports CSV diagnostic snapshots.
- **CPU Scheduler & Benchmark:** Runs FCFS, SJF, and Round Robin on custom inputs or live Windows processes with Gantt and comparison charts.
- **Memory & Page Fault Analyzer:** Evaluates FIFO, LRU, and Optimal (OPT) page replacement across 2-7 page frames.
- **Deadlock & Thread Auditor:** Combines Bankers Algorithm safety checks with live JVM ThreadMXBean circular-wait deadlock detection.

## Run Locally (Windows)
~~~powershell
mvn clean javafx:run
~~~

## Download Standalone Windows App
Download **SystemPulseOS-Windows-x64.zip** (no Java installation required) from [GitHub Releases](https://github.com/shekshaheedbaba-max/OS-SIMULATOR/releases/latest).
