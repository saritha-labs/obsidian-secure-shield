import subprocess, os, textwrap

FRAMES_DIR = "/tmp/demo-frames"
os.makedirs(FRAMES_DIR, exist_ok=True)
W, H = 960, 540
FONT = "/System/Library/Fonts/Menlo.ttc"
SIZE = 14
LINE = 18

frames = [
 ("title", None, [
   "obsidian-secure-shield",
   "",
   "Live payment flow (real run, mock provider)",
   "SCA threshold lowered to 1.00 for the demo so a 4.00 charge triggers 3-D Secure.",
   "",
   "Steps:",
   "  1. Login as alice (MEMBER) and admin (ADMIN)",
   "  2. Tokenize a card (provider token only)",
   "  3. Charge 4.00 USD -> REQUIRES_ACTION",
   "  4. Idempotent replay -> same payment, no second charge",
   "  5. 3-D Secure challenge -> CAPTURED",
   "  6. Refund by admin -> SUCCEEDED",
   "  7. Card data in the body -> 400 Bad Request",
 ]),
 ("login-alice", '$ curl -s -X POST /api/v1/auth/login -d \'{"username":"alice","password":"DemoPass!2026"}\'',
   ['{', '  "accessToken": "eyJhbGciOi... (900s, MEMBER)",', '  "tokenType": "Bearer"', '}']),
 ("login-admin", '$ curl -s -X POST /api/v1/auth/login -d \'{"username":"admin","password":"DemoPass!2026"}\'',
   ['{', '  "accessToken": "eyJhbGciOi... (900s, ADMIN)",', '  "tokenType": "Bearer"', '}']),
 ("tokenize", '$ curl -s -X POST /api/v1/payments/methods -H "Authorization: Bearer $TOKEN" \\',
   ['  -d \'{"providerToken":"tok_visa_4242","brand":"Visa","last4":"4242",', '       "expMonth":12,"expYear":2027}\'', '',
   '{', '  "id": "38bc6d31-...",', '  "brand": "Visa", "last4": "4242",', '  "expMonth": 12, "expYear": 2027, "expired": false', '}']),
 ("charge", '$ curl -s -X POST /api/v1/payments -H "Idempotency-Key: pay-demo-1" \\',
   ['  -d \'{"amount":4.00,"currency":"USD","paymentMethodId":"..."}\'', '',
   '{', '  "transactionId": "36dd9e01-...",', '  "status": "REQUIRES_ACTION",', '  "amount": "4.00", "currency": "USD",', '  "requiresAction": true,', '  "nextActionUrl": "https://3ds.payments.test/challenge/..."', '}']),
 ("replay", '$ curl -s -X POST /api/v1/payments -H "Idempotency-Key: pay-demo-1" ...',
   ['{', '  "transactionId": "36dd9e01-...",   # same id', '  "status": "REQUIRES_ACTION",  # no second charge', '  "amount": "4.00", "currency": "USD"', '}']),
 ("confirm", '$ curl -s -X POST /api/v1/payments/36dd.../confirm?challengeToken=challenge-ok',
   ['{', '  "transactionId": "36dd9e01-...",', '  "status": "CAPTURED",', '  "requiresAction": false', '}']),
 ("refund", '$ curl -s -X POST /api/v1/payments/36dd.../refunds -H "Authorization: Bearer $ADMIN" \\',
   ['  -d \'{"amount":4.00,"currency":"USD","reason":"demo refund"}\'', '',
   '{', '  "refundId": "494b7a35-...",', '  "status": "SUCCEEDED",', '  "amount": "4.00"', '}']),
 ("carddata", '$ curl -s -X POST /api/v1/payments/methods -d \'{"providerToken":"4111111111111111",...}\'',
   ['{', '  "status": 400, "title": "Bad Request",', '  "detail": "Validation failed",', '  "fieldErrors": {', '    "providerToken": "The provider token must start with tok_"', '  }', '}']),
 ("done", None, [
   "Flow complete.",
   "",
   "Token-only cards, idempotent charges, 3-D Secure, refunds,",
   "and card-data rejection all verified on a live instance.",
 ]),
]

pngs = []
for name, cmd, out in frames:
    cmdfile = os.path.join(FRAMES_DIR, f"{name}.cmd.txt")
    outfile = os.path.join(FRAMES_DIR, f"{name}.out.txt")
    with open(cmdfile, "w") as f:
        f.write((cmd or "") + "\n")
    with open(outfile, "w") as f:
        f.write("\n".join(out) + "\n")

    png = os.path.join(FRAMES_DIR, f"{name}.png")
    pngs.append(png)

    # Build annotate args: command in green at top, output in light gray below
    args = ["magick", "-size", f"{W}x{H}", "xc:#1e1e2e"]
    y = 36
    if cmd:
        args += ["-font", FONT, "-pointsize", str(SIZE), "-fill", "#a6e3a1",
                 "-annotate", f"+24+{y}", f"@{cmdfile}"]
        # compute height of cmd block
        cmd_lines = (cmd.count("\n") + 1)
        y += cmd_lines * LINE + 8
    # output
    args += ["-font", FONT, "-pointsize", str(SIZE), "-fill", "#cdd6f4",
             "-annotate", f"+24+{y}", f"@{outfile}"]
    args.append(png)
    subprocess.run(args, check=True)

# Assemble GIF
gif = "/tmp/demo-flow.gif"
# Use convert (magick) to combine
cmd = ["magick", "-delay", "180", "-loop", "0"] + pngs + ["-delay", "300", pngs[-1], gif]
# simpler: all frames same delay, last longer via duplicate
subprocess.run(["magick", "-delay", "180", "-loop", "0"] + pngs + [gif], check=True)
print("wrote", gif)
print("frames:", len(pngs))
