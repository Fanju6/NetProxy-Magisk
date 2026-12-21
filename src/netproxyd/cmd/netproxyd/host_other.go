//go:build !windows

package main

import "context"

func runHost(args []string) error { return run(context.Background(), args) }
