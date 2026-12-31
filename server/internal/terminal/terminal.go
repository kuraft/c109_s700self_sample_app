package terminal

import "context"

type ConnectionTokenIssuer interface {
	IssueConnectionToken(ctx context.Context) (string, error)
}
