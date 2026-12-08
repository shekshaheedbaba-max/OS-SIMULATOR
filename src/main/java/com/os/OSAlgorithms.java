package com.os;

import java.util.*;

public class OSAlgorithms {

    public static class GanttRecord {
        public String pid;
        public int duration;

        public GanttRecord(String pid, int duration) {
            this.pid = pid;
            this.duration = duration;
        }
    }

    public record BenchmarkResult(
            String algorithm,
            double avgWaitingTime,
            double avgTurnaroundTime,
            int totalCompletionTime,
            int contextSwitches
    ) {}

    // --- CPU SCHEDULING ---
    public static List<GanttRecord> calculateFCFS(List<OSProcess> inputProcesses) {
        List<GanttRecord> gantt = new ArrayList<>();
        List<OSProcess> processes = new ArrayList<>(inputProcesses);
        for (OSProcess p : processes) p.reset();
        processes.sort(Comparator.comparingInt(OSProcess::getArrivalTime));

        int currentTime = 0;
        for (OSProcess p : processes) {
            if (currentTime < p.getArrivalTime()) {
                gantt.add(new GanttRecord("IDLE", p.getArrivalTime() - currentTime));
                currentTime = p.getArrivalTime();
            }
            gantt.add(new GanttRecord(p.getPid(), p.getBurstTime()));
            currentTime += p.getBurstTime();
            p.setCompletionTime(currentTime);
            p.setTurnaroundTime(p.getCompletionTime() - p.getArrivalTime());
            p.setWaitingTime(p.getTurnaroundTime() - p.getBurstTime());
        }
        return gantt;
    }

    public static List<GanttRecord> calculateSJF(List<OSProcess> inputProcesses) {
        List<GanttRecord> gantt = new ArrayList<>();
        List<OSProcess> processes = new ArrayList<>(inputProcesses);
        for (OSProcess p : processes) p.reset();
        processes.sort(Comparator.comparingInt(OSProcess::getArrivalTime));

        int currentTime = 0, completed = 0, n = processes.size();
        boolean[] isDone = new boolean[n];

        while (completed != n) {
            int idx = -1, minBurst = Integer.MAX_VALUE;
            for (int i = 0; i < n; i++) {
                if (processes.get(i).getArrivalTime() <= currentTime && !isDone[i]) {
                    if (processes.get(i).getBurstTime() < minBurst) {
                        minBurst = processes.get(i).getBurstTime();
                        idx = i;
                    }
                }
            }
            if (idx != -1) {
                OSProcess p = processes.get(idx);
                gantt.add(new GanttRecord(p.getPid(), p.getBurstTime()));
                currentTime += p.getBurstTime();
                p.setCompletionTime(currentTime);
                p.setTurnaroundTime(p.getCompletionTime() - p.getArrivalTime());
                p.setWaitingTime(p.getTurnaroundTime() - p.getBurstTime());
                isDone[idx] = true;
                completed++;
            } else {
                if (!gantt.isEmpty() && gantt.get(gantt.size() - 1).pid.equals("IDLE")) {
                    gantt.get(gantt.size() - 1).duration++;
                } else {
                    gantt.add(new GanttRecord("IDLE", 1));
                }
                currentTime++;
            }
        }
        return gantt;
    }

    public static List<GanttRecord> calculateRR(List<OSProcess> inputProcesses, int timeQuantum) {
        int quantum = Math.max(1, timeQuantum);
        List<GanttRecord> gantt = new ArrayList<>();
        List<OSProcess> processes = new ArrayList<>(inputProcesses);
        for (OSProcess p : processes) p.reset();
        processes.sort(Comparator.comparingInt(OSProcess::getArrivalTime));

        Queue<OSProcess> queue = new LinkedList<>();
        int currentTime = 0, completed = 0, n = processes.size(), pIdx = 0;

        while (completed < n) {
            while (pIdx < n && processes.get(pIdx).getArrivalTime() <= currentTime) {
                queue.add(processes.get(pIdx));
                pIdx++;
            }
            if (queue.isEmpty()) {
                if (!gantt.isEmpty() && gantt.get(gantt.size() - 1).pid.equals("IDLE")) {
                    gantt.get(gantt.size() - 1).duration++;
                } else {
                    gantt.add(new GanttRecord("IDLE", 1));
                }
                currentTime++;
                continue;
            }
            OSProcess p = queue.poll();
            int execTime = Math.min(p.getRemainingTime(), quantum);
            gantt.add(new GanttRecord(p.getPid(), execTime));
            currentTime += execTime;
            p.setRemainingTime(p.getRemainingTime() - execTime);

            while (pIdx < n && processes.get(pIdx).getArrivalTime() <= currentTime) {
                queue.add(processes.get(pIdx));
                pIdx++;
            }
            if (p.getRemainingTime() > 0) {
                queue.add(p);
            } else {
                p.setCompletionTime(currentTime);
                p.setTurnaroundTime(p.getCompletionTime() - p.getArrivalTime());
                p.setWaitingTime(p.getTurnaroundTime() - p.getBurstTime());
                completed++;
            }
        }
        return gantt;
    }

    public static List<BenchmarkResult> benchmarkAll(List<OSProcess> source, int timeQuantum) {
        if (source.isEmpty()) return List.of();
        List<BenchmarkResult> results = new ArrayList<>();

        // 1. FCFS
        List<OSProcess> fcfsCopy = cloneProcesses(source);
        List<GanttRecord> fcfsGantt = calculateFCFS(fcfsCopy);
        results.add(summarize("FCFS", fcfsCopy, fcfsGantt));

        // 2. SJF
        List<OSProcess> sjfCopy = cloneProcesses(source);
        List<GanttRecord> sjfGantt = calculateSJF(sjfCopy);
        results.add(summarize("SJF (Non-Preemptive)", sjfCopy, sjfGantt));

        // 3. Round Robin
        List<OSProcess> rrCopy = cloneProcesses(source);
        List<GanttRecord> rrGantt = calculateRR(rrCopy, timeQuantum);
        results.add(summarize("Round Robin (Q=" + Math.max(1, timeQuantum) + ")", rrCopy, rrGantt));

        return results;
    }

    private static List<OSProcess> cloneProcesses(List<OSProcess> source) {
        List<OSProcess> copy = new ArrayList<>();
        for (OSProcess p : source) {
            copy.add(new OSProcess(p.getPid(), p.getArrivalTime(), p.getBurstTime()));
        }
        return copy;
    }

    private static BenchmarkResult summarize(String name, List<OSProcess> procs, List<GanttRecord> gantt) {
        double avgWt = procs.stream().mapToInt(OSProcess::getWaitingTime).average().orElse(0.0);
        double avgTat = procs.stream().mapToInt(OSProcess::getTurnaroundTime).average().orElse(0.0);
        int maxComp = procs.stream().mapToInt(OSProcess::getCompletionTime).max().orElse(0);
        int switches = 0;
        String prev = null;
        for (GanttRecord rec : gantt) {
            if (!rec.pid.equals("IDLE")) {
                if (prev != null && !prev.equals(rec.pid)) switches++;
                prev = rec.pid;
            }
        }
        return new BenchmarkResult(name, avgWt, avgTat, maxComp, switches);
    }

    // --- MEMORY MANAGEMENT ---
    public static int countFIFOFaults(int[] pages, int capacity) {
        Set<Integer> memory = new HashSet<>(capacity);
        Queue<Integer> queue = new LinkedList<>();
        int pageFaults = 0;
        for (int page : pages) {
            if (!memory.contains(page)) {
                if (memory.size() == capacity) memory.remove(queue.poll());
                memory.add(page);
                queue.add(page);
                pageFaults++;
            }
        }
        return pageFaults;
    }

    public static int countLRUFaults(int[] pages, int capacity) {
        Set<Integer> memory = new HashSet<>(capacity);
        Map<Integer, Integer> indexes = new HashMap<>();
        int pageFaults = 0;
        for (int i = 0; i < pages.length; i++) {
            int page = pages[i];
            if (!memory.contains(page)) {
                if (memory.size() == capacity) {
                    int lru = Integer.MAX_VALUE, val = Integer.MIN_VALUE;
                    for (int memPage : memory) {
                        if (indexes.get(memPage) < lru) {
                            lru = indexes.get(memPage);
                            val = memPage;
                        }
                    }
                    memory.remove(val);
                }
                memory.add(page);
                pageFaults++;
            }
            indexes.put(page, i);
        }
        return pageFaults;
    }

    public static int countOptimalFaults(int[] pages, int capacity) {
        Set<Integer> memory = new HashSet<>(capacity);
        int pageFaults = 0;
        for (int i = 0; i < pages.length; i++) {
            int page = pages[i];
            if (!memory.contains(page)) {
                if (memory.size() == capacity) {
                    int farthest = -1, victim = -1;
                    for (int memPage : memory) {
                        int nextUse = Integer.MAX_VALUE;
                        for (int j = i + 1; j < pages.length; j++) {
                            if (pages[j] == memPage) {
                                nextUse = j;
                                break;
                            }
                        }
                        if (nextUse > farthest) {
                            farthest = nextUse;
                            victim = memPage;
                        }
                    }
                    memory.remove(victim);
                }
                memory.add(page);
                pageFaults++;
            }
        }
        return pageFaults;
    }

    public static String calculateFIFO(int[] pages, int capacity) {
        int faults = countFIFOFaults(pages, capacity);
        double hitRatio = pages.length == 0 ? 0 : ((pages.length - faults) * 100.0 / pages.length);
        return String.format("Algorithm: FIFO | Frames: %d%nTotal References: %d | Page Faults: %d | Page Hits: %d (%.1f%% Hit Ratio)",
                capacity, pages.length, faults, pages.length - faults, hitRatio);
    }

    public static String calculateLRU(int[] pages, int capacity) {
        int faults = countLRUFaults(pages, capacity);
        double hitRatio = pages.length == 0 ? 0 : ((pages.length - faults) * 100.0 / pages.length);
        return String.format("Algorithm: LRU | Frames: %d%nTotal References: %d | Page Faults: %d | Page Hits: %d (%.1f%% Hit Ratio)",
                capacity, pages.length, faults, pages.length - faults, hitRatio);
    }

    public static String calculateOptimal(int[] pages, int capacity) {
        int faults = countOptimalFaults(pages, capacity);
        double hitRatio = pages.length == 0 ? 0 : ((pages.length - faults) * 100.0 / pages.length);
        return String.format("Algorithm: Optimal (OPT) | Frames: %d%nTotal References: %d | Page Faults: %d | Page Hits: %d (%.1f%% Hit Ratio)",
                capacity, pages.length, faults, pages.length - faults, hitRatio);
    }

    // --- DEADLOCK HANDLING (BANKER'S) ---
    public static String calculateBankers(int n, int m, int[][] alloc, int[][] max, int[] avail) {
        int[][] need = new int[n][m];
        for (int i = 0; i < n; i++) {
            for (int j = 0; j < m; j++) {
                need[i][j] = max[i][j] - alloc[i][j];
                if (need[i][j] < 0) {
                    return "Invalid Input: Allocation exceeds Max claim for Process P" + i + ".";
                }
            }
        }

        boolean[] finish = new boolean[n];
        int[] safeSeq = new int[n];
        int[] work = Arrays.copyOf(avail, m);
        int count = 0;

        while (count < n) {
            boolean found = false;
            for (int p = 0; p < n; p++) {
                if (!finish[p]) {
                    int j;
                    for (j = 0; j < m; j++) {
                        if (need[p][j] > work[j]) break;
                    }
                    if (j == m) {
                        for (int k = 0; k < m; k++) work[k] += alloc[p][k];
                        safeSeq[count++] = p;
                        finish[p] = true;
                        found = true;
                    }
                }
            }
            if (!found) {
                return "STATUS: UNSAFE STATE — Deadlock risk detected! No valid safe execution sequence exists.";
            }
        }
        StringBuilder res = new StringBuilder("STATUS: SAFE STATE — System is deadlock-free.\nSafe Execution Sequence: ");
        for (int i = 0; i < n; i++) {
            res.append("P").append(safeSeq[i]).append(i != n - 1 ? " -> " : "");
        }
        return res.toString();
    }
}