"""Send a scan to the backend. Errors never include the token or the response body."""

import httpx


class UploadError(RuntimeError):
    pass


def upload(api_url: str, token: str, payload: dict, transport: httpx.BaseTransport | None = None) -> dict:
    try:
        # trust_env=False: a proxy from the environment must not see a plain HTTP localhost request.
        # Redirects are not followed, so the token only goes to the configured server.
        with httpx.Client(transport=transport, trust_env=False, follow_redirects=False, timeout=30) as client:
            response = client.post(f"{api_url}/scans", json=payload, headers={"X-Scanner-Token": token})
    except (httpx.HTTPError, httpx.InvalidURL) as error:
        raise UploadError(f"Could not reach the backend ({type(error).__name__})") from None
    if not response.is_success:
        raise UploadError(f"The backend rejected the scan (HTTP {response.status_code})")
    try:
        return response.json()
    except ValueError:
        raise UploadError("The backend returned an unexpected response") from None
