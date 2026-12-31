package stripeterminal

import (
	"context"

	"github.com/stripe/stripe-go/v87"
)

type Issuer struct {
	client *stripe.Client
}

func NewIssuer(client *stripe.Client) *Issuer {
	return &Issuer{client: client}
}

func (i *Issuer) IssueConnectionToken(ctx context.Context) (string, error) {
	t, err := i.client.V1TerminalConnectionTokens.Create(ctx, &stripe.TerminalConnectionTokenCreateParams{})
	if err != nil {
		return "", err
	}
	return t.Secret, nil
}
