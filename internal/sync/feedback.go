package sync

import (
	"bytes"
	"context"
	"errors"
	"fmt"
	"mime/multipart"
	"net/http"
	"net/textproto"
)

// Feedback is what a user writes to the people who make Meiro.
type Feedback struct {
	// ID is made once. Sent again with the same ID it is the same feedback to
	// the server, so a retry after a lost answer does not arrive twice.
	ID         string
	Text       string
	AppVersion string
	Device     string
	OS         string
	// Images are JPEG pictures, in the order shown.
	Images [][]byte
	// Logs is the app's log, gzipped, or nil without one.
	Logs []byte
}

// SendFeedback sends f. It returns nil too when the server had it already.
func (c *Client) SendFeedback(ctx context.Context, f Feedback) error {
	var body bytes.Buffer
	form := multipart.NewWriter(&body)
	for _, field := range [][2]string{
		{"id", f.ID},
		{"text", f.Text},
		{"platform", "desktop"},
		{"app_version", f.AppVersion},
		{"device", f.Device},
		{"os", f.OS},
	} {
		if err := form.WriteField(field[0], field[1]); err != nil {
			return err
		}
	}
	for i, data := range f.Images {
		if err := writeFile(form, "image", fmt.Sprintf("screenshot-%d.jpg", i+1), "image/jpeg", data); err != nil {
			return err
		}
	}
	if len(f.Logs) > 0 {
		if err := writeFile(form, "logs", "meiro.log.gz", "application/gzip", f.Logs); err != nil {
			return err
		}
	}
	if err := form.Close(); err != nil {
		return err
	}
	var out struct {
		ID string `json:"id"`
	}
	err := c.send(ctx, http.MethodPost, "/api/v1/feedback", &body, http.Header{"Content-Type": {form.FormDataContentType()}}, &out)
	if err == nil && out.ID == "" {
		// Something in between answered in the server's place.
		return errors.New("the answer names no feedback")
	}
	return err
}

func writeFile(form *multipart.Writer, field, name, contentType string, data []byte) error {
	part, err := form.CreatePart(textproto.MIMEHeader{
		"Content-Disposition": {fmt.Sprintf(`form-data; name=%q; filename=%q`, field, name)},
		"Content-Type":        {contentType},
	})
	if err != nil {
		return err
	}
	_, err = part.Write(data)
	return err
}
