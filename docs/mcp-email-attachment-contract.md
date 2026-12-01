# MCP server change needed for "Email SARIF"

The platform emails a SARIF report by calling the **`gmail_send_email`** tool of the MCP server on Railway
(`D:\Pranjali_projects\mcp_Server\My_MCP_server`) over its SSE transport. That tool cannot send attachments today.
This is the change the MCP server needs. Nothing else on the server has to change.

## What the platform sends

```jsonc
// tools/call  name = "gmail_send_email"
{
  "to": ["someone@example.com"],
  "subject": "SARIF report: acme-shop-a1a1a1a (12 findings)",
  "body": "plain text",
  "isHtml": false,
  "attachments": [
    {
      "filename": "acme-shop-a1a1a1a.sarif",
      "mimeType": "application/sarif+json",
      "contentBase64": "eyJ2ZXJzaW9uIjoi..."   // standard base64 of the file bytes
    }
  ]
}
```

`attachments` is **optional**: calls without it must behave exactly as they do now.

## Required changes (in the MCP repo)

1. **`src/models/gmail.models.ts`**: add an optional `attachments` array to the Zod schema:
   `filename` (1 to 255 chars, no `/`, `\`, CR, LF or control characters), `mimeType` (matches `type/subtype`, no CR/LF),
   `contentBase64` (valid base64, not empty). Limit the count (for example 5) and the total decoded size (for example 10 MB).
   Keep the type exports (`DraftEmailParams`, `SendEmailParams`) in step.
2. **`src/services/mimeBuilder.ts`**: when attachments are present, build `multipart/mixed` with a random boundary:
   a first part with the body (`text/plain` or `text/html`, UTF-8) and one part per attachment
   (`Content-Type: <mimeType>; name="<filename>"`, `Content-Disposition: attachment; filename="<filename>"`,
   `Content-Transfer-Encoding: base64`, content wrapped at 76 characters). Without attachments, keep today's single-part output.
   Encode a non-ASCII filename with RFC 2047 or RFC 5987.
3. **`src/tools/gmail/gmailSendEmailTool.ts`**: add `attachments` to `inputSchema.properties` (array of objects with the
   three fields above). **This is how the platform detects support**: before sending it calls `tools/list` and refuses to
   send unless `gmail_send_email.inputSchema.properties` contains `attachments`. Without that, an old server would silently
   drop the attachment (Zod strips unknown keys) and still report success.
   Update the tool description to mention attachments.
4. Optionally also add `attachments` to `gmail_create_draft` (same schema, same builder).
5. Tests (the repo has none yet; `vitest` is already a devDependency): a plain message is unchanged; a message with one
   attachment is `multipart/mixed` with the file base64-encoded and a decodable body; a `filename` containing CR/LF or a
   path separator is rejected; an oversized total is rejected.
6. Deploy (push; Railway rebuilds from the Dockerfile). No new environment variables and no new OAuth scope:
   `gmail.compose` already covers sending with attachments.

## Success response

Keep returning the existing text content, JSON with `success: true` and `messageId`. The platform reads `messageId`
if present and treats `isError: true` as a failed send.

## How to check it works

With the server running (`MCP_TRANSPORT=http`, `API_KEY` set):

```
npx tsx test-client.ts http://localhost:3000/sse <API_KEY>
```

extend `test-client.ts` to call `gmail_send_email` with an `attachments` entry and confirm the received mail has the file.
