package com.os.telemetry;

import oshi.SystemInfo;
import oshi.hardware.CentralProcessor;
import oshi.hardware.GlobalMemory;
import oshi.software.os.OperatingSystem;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class TelemetryService {

    public record LiveProcessMetric(
            int pid,
            String name,
            double cpuPercent,
            double memoryMb,
            int threads,
            long cpuBurstMs
    ) {}

    public record SystemSnapshot(
            double totalCpuPercent,
            double usedMemoryGb,
            double totalMemoryGb,
            List<LiveProcessMetric> topProcesses
    ) {}

    private final CentralProcessor processor;
    private final GlobalMemory memory;
    private final OperatingSystem os;

    private long[] prevCpuTicks;
    private Map<Integer, oshi.software.os.OSProcess> prevProcesses = new HashMap<>();

    public TelemetryService() {
        SystemInfo systemInfo = new SystemInfo();
        this.processor = systemInfo.getHardware().getProcessor();
        this.memory = systemInfo.getHardware().getMemory();
        this.os = systemInfo.getOperatingSystem();
        this.prevCpuTicks = processor.getSystemCpuLoadTicks();
    }

    public SystemSnapshot pollSnapshot(int limit) {
        double cpuLoad = processor.getSystemCpuLoadBetweenTicks(prevCpuTicks) * 100.0;
        prevCpuTicks = processor.getSystemCpuLoadTicks();

        long totalBytes = memory.getTotal();
        long availableBytes = memory.getAvailable();
        double totalGb = totalBytes / (1024.0 * 1024.0 * 1024.0);
        double usedGb = (totalBytes - availableBytes) / (1024.0 * 1024.0 * 1024.0);

        List<oshi.software.os.OSProcess> rawProcesses = os.getProcesses(
                OperatingSystem.ProcessFiltering.ALL_PROCESSES,
                OperatingSystem.ProcessSorting.CPU_DESC,
                limit
        );

        List<LiveProcessMetric> metrics = new ArrayList<>();
        Map<Integer, oshi.software.os.OSProcess> currentMap = new HashMap<>();

        for (oshi.software.os.OSProcess p : rawProcesses) {
            int pid = p.getProcessID();
            currentMap.put(pid, p);

            oshi.software.os.OSProcess prev = prevProcesses.get(pid);
            double procCpu = (prev != null)
                    ? p.getProcessCpuLoadBetweenTicks(prev) * 100.0
                    : p.getProcessCpuLoadCumulative() * 100.0;

            double rssMb = p.getResidentSetSize() / (1024.0 * 1024.0);
            long totalBurstMs = p.getKernelTime() + p.getUserTime();

            metrics.add(new LiveProcessMetric(
                    pid,
                    p.getName(),
                    Math.max(0.0, procCpu),
                    rssMb,
                    p.getThreadCount(),
                    totalBurstMs
            ));
        }

        prevProcesses = currentMap;
        return new SystemSnapshot(Math.max(0.0, cpuLoad), usedGb, totalGb, metrics);
    }
}