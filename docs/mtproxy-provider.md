# MTProxy provider

Open **MTProxy Provider** on the start or phone-number screen. Select **Public** and enter the provider host and port, or select **Private** and paste the profile supplied by its operator. **Refresh** saves the downloaded catalogue and provider together. The last saved list remains available after restart and after a failed refresh.

Highlight an entry and choose **Use selected** to save it as the MTProxy route. **Find working** tries the saved entries in order and saves the first one that returns a matching MTProto `resPQ`. Press **Back** during the check to cancel. **Connect** then opens the Telegram session over the chosen route.

## Self-host a provider

Run the commands from the repository root with Python 3. Keep runtime configuration in a directory accessible only to the service operator and service account.

```sh
python -m pip install -r tools/mtproxy-provider/requirements.txt
```

Put one `tg://proxy` link per line in `catalogue.txt`. The server preserves the order and normalizes the secret to hex. The catalogue limit is 4096 bytes after normalization, including its header and line endings.

Choose a TCP port for the public catalogue and start the provider.

```sh
python tools/mtproxy-provider/provider.py serve --mode public --bind 0.0.0.0 --port 27469 --catalogue catalogue.txt
```

Users enter the advertised host and port. Public catalogues travel in cleartext.

### Private provider

Generate the server identity on the provider host. Export its public key to a trusted provisioning machine.

```sh
python tools/mtproxy-provider/provider.py server-key --output server.key
python tools/mtproxy-provider/provider.py server-public --private-key server.key > server-public.hex
```

Generate a client profile on the provisioning machine. Send the profile privately to the client and add the generated ID and public key mapping to `clients.json` on the server.

```sh
python tools/mtproxy-provider/provider.py client-profile --endpoint provider.example:27469 --server-public server-public.hex --profile client.profile --registration registration.json
```

For the first client, use `registration.json` as `clients.json`. Merge later registrations into the same JSON object. Validate the configuration before starting or restarting the service.

```sh
python tools/mtproxy-provider/provider.py check --mode private --catalogue catalogue.txt --private-key server.key --clients clients.json
python tools/mtproxy-provider/provider.py serve --mode private --bind 0.0.0.0 --port 27469 --catalogue catalogue.txt --private-key server.key --clients clients.json
```

To revoke a client, remove its ID and restart the service. This prevents further downloads. Rotate a proxy's own secret when previously downloaded links need to stop working.

### Build with a default provider

Pass a file containing one `host:port` line or one `mpp1:…` private profile. The saved device profile takes precedence once a catalogue has been downloaded.

```powershell
pwsh -File tools/build.ps1 -Target tg -Env production -Release -EmbedProxyProvider -ProxyProviderFile <profile-file> -ArtifactName tg-private
```

Treat a JAR with a private profile as a credential. Anyone with a copy can extract the client key. Keep the profile and the JAR in local, ignored storage and share them through your private distribution channel.

## HTTP protocol v1

A public `GET /v1/proxies` returns ASCII `MPP1\n` followed by zero or more canonical `tg://proxy?server=host&port=port&secret=hex\n` rows. A private endpoint returns `403` for this GET.

Each private client profile is `mpp1:host:port:id:server_public:client_private`. The ID is 16 bytes and each key is 32 bytes, all encoded as hex. The server knows the client's public key. The client pins the server's public key from the profile.

Private requests and successful responses carry binary bodies. `Box(nonce, message)` uses NaCl `crypto_box_easy` with a 16-byte tag followed by the XSalsa20 ciphertext. `+` concatenates byte strings.

| Request | Request body | Success body |
| --- | --- | --- |
| `POST /v1/challenge` | Client ID (16 bytes) `+` client nonce `N` (16 bytes) | Random challenge `C` (23 bytes) `+ Box(C + 0x00, N)` |
| `POST /v1/proxies` | Client ID `+ C + Box(C + 0x01, N)` | `Box(C + 0x02, catalogue)` |

The server expires challenges after 60 seconds and removes each accepted challenge before returning a catalogue. Clients verify the echoed nonce and authenticate the catalogue before saving it. Private HTTP exposes endpoint and traffic metadata. The long-lived keys protect access to the contents and should be used only for this protocol.
