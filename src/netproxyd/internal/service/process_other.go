//go:build !windows

package service

func findOwnedCore(string, int) int { return 0 }
