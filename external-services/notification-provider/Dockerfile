FROM golang:1.25-alpine AS build

WORKDIR /src
COPY go.mod ./
COPY *.go ./
RUN CGO_ENABLED=0 go build -o /out/notification-provider .

FROM alpine:3.22

WORKDIR /app
COPY --from=build /out/notification-provider /app/notification-provider
ENV PORT=8080
ENV DATA_FILE=/data/notification-provider.json
EXPOSE 8080
CMD ["/app/notification-provider"]
