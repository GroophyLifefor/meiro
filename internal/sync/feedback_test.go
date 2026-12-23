package sync

import (
	"context"
	"errors"
	"io"
	"mime"
	"mime/multipart"
	"net/http"
	"net/http/httptest"
	"reflect"
	"testing"
)

type feedbackPart struct{ name, file, contentType, body string }

func TestSendFeedbackSendsThePartsOfTheContract(t *testing.T) {
	var parts []feedbackPart
	status := http.StatusCreated
	server := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		if r.Method != http.MethodPost || r.URL.Path != "/api/v1/feedback" || r.Header.Get("Authorization") != "Bearer TOKEN" {
			t.Errorf("%s %s, authorization %q", r.Method, r.URL.Path, r.Header.Get("Authorization"))
		}
		kind, params, err := mime.ParseMediaType(r.Header.Get("Content-Type"))
		if err != nil || kind != "multipart/form-data" {
			t.Errorf("content type %q: %v", kind, err)
		}
		parts = nil
		for form := multipart.NewReader(r.Body, params["boundary"]); ; {
			part, err := form.NextPart()
			if errors.Is(err, io.EOF) {
				break
			}
			if err != nil {
				t.Error(err)
				break
			}
			body, _ := io.ReadAll(part)
			parts = append(parts, feedbackPart{part.FormName(), part.FileName(), part.Header.Get("Content-Type"), string(body)})
		}
		w.WriteHeader(status)
		_, _ = io.WriteString(w, `{"id":"the-id"}`)
	}))
	defer server.Close()
	client := &Client{BaseURL: server.URL, Token: "TOKEN"}

	full := Feedback{
		ID: "the-id", Text: "müzik durdu\nsonra", AppVersion: "0.4.18", Device: "laptop", OS: "Linux 7.0",
		Images: [][]byte{[]byte("one"), []byte("two")}, Logs: []byte("packed"),
	}
	if err := client.SendFeedback(context.Background(), full); err != nil {
		t.Fatal(err)
	}
	fields := []feedbackPart{
		{"id", "", "", "the-id"},
		{"text", "", "", "müzik durdu\nsonra"},
		{"platform", "", "", "desktop"},
		{"app_version", "", "", "0.4.18"},
		{"device", "", "", "laptop"},
		{"os", "", "", "Linux 7.0"},
	}
	want := append(append([]feedbackPart{}, fields...),
		feedbackPart{"image", "screenshot-1.jpg", "image/jpeg", "one"},
		feedbackPart{"image", "screenshot-2.jpg", "image/jpeg", "two"},
		feedbackPart{"logs", "meiro.log.gz", "application/gzip", "packed"},
	)
	if !reflect.DeepEqual(parts, want) {
		t.Errorf("parts = %q\nwant %q", parts, want)
	}

	// Already there, and with nothing attached: no empty file parts.
	status = http.StatusOK
	full.Images, full.Logs = nil, nil
	if err := client.SendFeedback(context.Background(), full); err != nil {
		t.Fatal(err)
	}
	if !reflect.DeepEqual(parts, fields) {
		t.Errorf("parts = %q\nwant %q", parts, fields)
	}
}

func TestSendFeedbackBelievesOnlyTheServer(t *testing.T) {
	for name, c := range map[string]struct {
		status int
		body   string
	}{
		"a login page in between": {http.StatusOK, "<html>"},
		"another service":         {http.StatusOK, "{}"},
		"a refusal":               {http.StatusTooManyRequests, `{"error":"slow down"}`},
	} {
		server := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, _ *http.Request) {
			w.WriteHeader(c.status)
			_, _ = io.WriteString(w, c.body)
		}))
		err := (&Client{BaseURL: server.URL}).SendFeedback(context.Background(), Feedback{ID: "x", Text: "x"})
		server.Close()
		if err == nil {
			t.Errorf("%s was taken for a delivery", name)
		}
		var api *APIError
		if c.status == http.StatusTooManyRequests && (!errors.As(err, &api) || api.Status != c.status) {
			t.Errorf("%s: %v", name, err)
		}
	}
}
