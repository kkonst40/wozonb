FROM golang:1.25-alpine AS build

WORKDIR /src
COPY go.mod ./
COPY *.go ./
COPY hosted.html ./
RUN CGO_ENABLED=0 go build -o /out/payment-gateway .

FROM alpine:3.22

WORKDIR /app
COPY --from=build /out/payment-gateway /app/payment-gateway
ENV PORT=8080
ENV DATA_FILE=/data/payment-gateway.json
EXPOSE 8080
CMD ["/app/payment-gateway"]
