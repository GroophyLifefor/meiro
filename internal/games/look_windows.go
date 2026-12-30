package games

import (
	"strconv"
	"unsafe"

	"golang.org/x/sys/windows"
	"golang.org/x/sys/windows/registry"

	meirosync "github.com/elianiva/meiro/internal/sync"
)

var (
	user32            = windows.NewLazySystemDLL("user32.dll")
	getWindowRect     = user32.NewProc("GetWindowRect")
	monitorFromWindow = user32.NewProc("MonitorFromWindow")
	getMonitorInfo    = user32.NewProc("GetMonitorInfoW")

	getProcessMemoryInfo = windows.NewLazySystemDLL("kernel32.dll").NewProc("K32GetProcessMemoryInfo")
)

// Look reads what runs now. The names come from the system's list, so a game
// is recognised without touching it; only the program in front, and Java, are
// asked for more.
func Look() Snapshot {
	var snap Snapshot
	list, err := windows.CreateToolhelp32Snapshot(windows.TH32CS_SNAPPROCESS, 0)
	if err != nil {
		return snap
	}
	defer func() { _ = windows.CloseHandle(list) }()
	front := fullScreenProcess()
	steam := false
	entry := windows.ProcessEntry32{Size: uint32(unsafe.Sizeof(windows.ProcessEntry32{}))}
	for err = windows.Process32First(list, &entry); err == nil; err = windows.Process32Next(list, &entry) {
		p := Process{Program: Key(windows.UTF16ToString(entry.ExeFile[:]))}
		switch {
		case p.Program == "steam":
			steam = true
		case p.Program == "java" || p.Program == "javaw":
			p.Program = minecraftKey(p.Program, commandLine(entry.ProcessID))
		}
		if entry.ProcessID == front {
			p.Playing, p.MemoryMB = true, workingSetMB(front)
		}
		snap.Processes = append(snap.Processes, p)
	}
	if steam {
		// Steam leaves the last game in the registry when it crashes, so it
		// is only believed while it runs.
		snap.Steam = steamRunning()
	}
	return snap
}

// fullScreenProcess is the process whose window is in front and covers its
// monitor, or 0.
func fullScreenProcess() uint32 {
	window := windows.GetForegroundWindow()
	if window == 0 {
		return 0
	}
	var rect windows.Rect
	if ok, _, _ := getWindowRect.Call(uintptr(window), uintptr(unsafe.Pointer(&rect))); ok == 0 {
		return 0
	}
	const nearest = 2 // MONITOR_DEFAULTTONEAREST
	monitor, _, _ := monitorFromWindow.Call(uintptr(window), nearest)
	info := struct {
		size          uint32
		monitor, work windows.Rect
		flags         uint32
	}{}
	info.size = uint32(unsafe.Sizeof(info))
	if ok, _, _ := getMonitorInfo.Call(monitor, uintptr(unsafe.Pointer(&info))); ok == 0 {
		return 0
	}
	m := info.monitor
	if rect.Left > m.Left || rect.Top > m.Top || rect.Right < m.Right || rect.Bottom < m.Bottom {
		return 0
	}
	var pid uint32
	if _, err := windows.GetWindowThreadProcessId(window, &pid); err != nil {
		return 0
	}
	return pid
}

func workingSetMB(pid uint32) int {
	process, err := windows.OpenProcess(windows.PROCESS_QUERY_LIMITED_INFORMATION, false, pid)
	if err != nil {
		return 0
	}
	defer func() { _ = windows.CloseHandle(process) }()
	counters := struct {
		size, pageFaults                uint32
		peakWorkingSet, workingSet      uintptr
		peakPagedPool, pagedPool        uintptr
		peakNonPagedPool, nonPagedPool  uintptr
		pagefileUsage, peakPagefileUsed uintptr
	}{}
	counters.size = uint32(unsafe.Sizeof(counters))
	if ok, _, _ := getProcessMemoryInfo.Call(uintptr(process), uintptr(unsafe.Pointer(&counters)), uintptr(counters.size)); ok == 0 {
		return 0
	}
	return int(counters.workingSet >> 20)
}

func commandLine(pid uint32) string {
	process, err := windows.OpenProcess(windows.PROCESS_QUERY_LIMITED_INFORMATION, false, pid)
	if err != nil {
		return ""
	}
	defer func() { _ = windows.CloseHandle(process) }()
	var size uint32
	_ = windows.NtQueryInformationProcess(process, windows.ProcessCommandLineInformation, nil, 0, &size)
	if size == 0 {
		return ""
	}
	// The answer is a string's header and then its text, which the header
	// points to, so the buffer is aligned as the header has to be.
	buffer := make([]windows.NTUnicodeString, int(size)/int(unsafe.Sizeof(windows.NTUnicodeString{}))+1)
	if err := windows.NtQueryInformationProcess(process, windows.ProcessCommandLineInformation, unsafe.Pointer(&buffer[0]), size, &size); err != nil {
		return ""
	}
	return buffer[0].String()
}

// steamRunning is the game Steam says it runs, or the zero value.
func steamRunning() meirosync.GameProgram {
	key, err := registry.OpenKey(registry.CURRENT_USER, `Software\Valve\Steam`, registry.QUERY_VALUE)
	if err != nil {
		return meirosync.GameProgram{}
	}
	defer func() { _ = key.Close() }()
	id, _, err := key.GetIntegerValue("RunningAppID")
	if err != nil || id == 0 {
		return meirosync.GameProgram{}
	}
	root, _, _ := key.GetStringValue("SteamPath")
	app := strconv.FormatUint(id, 10)
	return meirosync.GameProgram{Program: "steam:" + app, Name: steamName(root, app)}
}
