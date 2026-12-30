package games

import (
	"os"
	"path/filepath"
	"regexp"
	"strings"
)

var (
	vdfName = regexp.MustCompile(`(?m)^\s*"name"\s+"((?:[^"\\]|\\.)*)"`)
	vdfPath = regexp.MustCompile(`(?m)^\s*"path"\s+"((?:[^"\\]|\\.)*)"`)
)

var vdfUnescape = strings.NewReplacer(`\\`, `\`, `\"`, `"`)

// steamName is the name of an app in the Steam at root, or in one of the other
// folders it installs games to. It is empty for one Steam did not install.
func steamName(root, appID string) string {
	folders := []string{root}
	if data, err := os.ReadFile(filepath.Join(root, "steamapps", "libraryfolders.vdf")); err == nil {
		for _, m := range vdfPath.FindAllStringSubmatch(string(data), -1) {
			folders = append(folders, vdfUnescape.Replace(m[1]))
		}
	}
	for _, folder := range folders {
		data, err := os.ReadFile(filepath.Join(folder, "steamapps", "appmanifest_"+appID+".acf"))
		if err != nil {
			continue
		}
		if m := vdfName.FindStringSubmatch(string(data)); m != nil {
			return vdfUnescape.Replace(m[1])
		}
	}
	return ""
}
