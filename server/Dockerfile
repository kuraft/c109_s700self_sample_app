# syntax=docker/dockerfile:1

FROM --platform=$BUILDPLATFORM golang:1.27-trixie AS builder
ARG TARGETOS TARGETARCH
WORKDIR /src
COPY go.mod go.sum ./
RUN go mod download
COPY . .
RUN CGO_ENABLED=0 GOOS=$TARGETOS GOARCH=$TARGETARCH go build -trimpath -ldflags="-s -w" -o /out/s700self-server ./cmd/s700self-server
RUN mkdir -p /out/data/exports

FROM gcr.io/distroless/static-debian13:nonroot
COPY --from=builder /out/s700self-server /usr/local/bin/s700self-server
COPY --from=builder --chown=65532:65532 /out/data /data
EXPOSE 8000
ENTRYPOINT ["/usr/local/bin/s700self-server"]
