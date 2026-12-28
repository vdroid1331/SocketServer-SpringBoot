# Socket server

Sends ride offers to drivers and receives their answers, over WebSocket with STOMP.

Part of a ride-hailing backend built from microservices. [uber-springboot-platform](https://github.com/vdroid1331/uber-springboot-platform) has the overview, the infrastructure and the scripts that start everything.

## WebSocket

Connect to `/ws` (through the gateway: `/driver/ws`). The token is checked when the connection opens. When it expires, the connection closes with code `4401`, and the app refreshes its token and connects again.

| Destination | Who | Purpose |
|---|---|---|
| Subscribe `/user/queue/ride-offers` | Drivers | Offers for this driver only |
| Send `/app/rideResponse` | Drivers | `{"response": true, "bookingId": 1}` |

Everything else is refused. `POST /api/socket/newride` is for the booking service only.

Set `SOCKET_PORT` if another program uses port 3002.

## Run

Java 25 and Docker are needed, and [UberSpringboot-Common](https://github.com/vdroid1331/UberSpringboot-Common) cloned next to this folder as `UberCommon`. It uses Kafka.

```bash
./gradlew build
```

builds it and runs the tests, which start their own containers. To run it with everything else, use `scripts/start-all.sh` in the platform repo. It listens on port 3002.
