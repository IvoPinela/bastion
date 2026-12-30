# 008: Smart home (Home Assistant)

Status: implemented; tested only against an invented Home Assistant, not a real one.

## User needs
- See the devices of the house by area, with sensor readings.
- Switch lights, switches, fans and on/off helpers.
- Try it in the demo without any setup.

## Configuration
In the backend `.env` only: `HA_URL`, `HA_TOKEN` (long-lived access token) and
`HA_HOUSE_ID` (the one house connected). If any is missing or unusable, the
screen shows the setup steps.

## API
- `GET /houses/{house_id}/smart`: `status` (ok, not_configured, unreachable,
  token_refused), `areas_known`, `devices`.
- `PUT /houses/{house_id}/smart/devices/{entity_id}` with `{"on": true|false}`.

Home Assistant calls: `GET /api/states`, `GET /api/states/<entity_id>`,
`POST /api/services/<domain>/turn_on|turn_off`, and `POST /api/template` with a
fixed template for areas.

## Rules
- Only owners and editors of house `HA_HOUSE_ID`; its viewers are refused and
  other houses are told it is not configured.
- Switchable: `light`, `switch`, `fan`, `input_boolean`. Read-only: `sensor`,
  `binary_sensor`. Every other domain (locks, alarms, covers, scripts) is neither
  listed nor accepted.
- The token never leaves the backend: not in answers, logs or errors.
- `HA_URL` must be http or https, without user, query or fragment. Redirects and
  environment proxies are not used. Requests have timeouts.
- Areas need an administrator's token; without one, devices are not grouped.
- Device and area names are untrusted text, shown as plain text.

## Limits and risks
- A long-lived token is not limited to these domains: whoever reads `.env`
  controls Home Assistant. The domain list is enforced by Bastion only.
- A switch, fan or helper may drive something sensitive (a garage relay, or an
  automation that unlocks a door). Bastion cannot know this.
- Plain http exposes the token on the local network.
- No live updates: states are read again after 10 seconds, after switching, or
  on Refresh.
- No rate limit and no record of who switched what.
